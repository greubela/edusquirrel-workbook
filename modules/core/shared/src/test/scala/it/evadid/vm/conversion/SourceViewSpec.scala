package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, ProgrammingConversionException}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.SourceSpan
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateBeExpression, ProgrammingStateInternalRepresentation}
import munit.FunSuite

/** What editors read through [[ProgrammingStateConverter]]: texts as written ([[SourceView]]), states read from
  * unfinished text, class diagrams, the entry function.
  */
class SourceViewSpec extends FunSuite {
  private def java(text: String) = ProgrammingStateConverter.source(text, Java)
  private def python(text: String) = ProgrammingStateConverter.source(text, Python)

  test("a text's view holds its declarations, unreadable parts and balance") {
    val java = ProgrammingStateConverter.source("class A {\n  int size;\n  void grow() { size = size + 1; }\n}", Java)
    assertEquals(java.declarations.classes.map(_.name), Vector("A"))
    assertEquals(java.declarations.classes.head.functions.map(_.name), Vector("grow"))
    assert(java.unreadable.isEmpty && java.balanced)
    val unfinished = ProgrammingStateConverter.source("def run():\n    go(\n", Python)
    assert(!unfinished.balanced)
    assertEquals(unfinished.declarations.functions.map(_.name), Vector("run"))
    intercept[ProgrammingConversionException](ProgrammingStateConverter.source("<project/>", SnapLanguage))
  }

  test("a text's definitions are named and placed as the definition paths of a program's module") {
    val text = "class A {\n  int size;\n  void grow(int by) { size = size + by; }\n}"
    val raw = ProgrammingStateConverter.readText(text, it.evadid.vm.conversion.project.SourceKind.JavaCompilationUnit)
    val (_, paths) = ProgrammingStateConverter.definitionPaths(raw).orThrow.values.head
    assertEquals(java(text).definitions, paths)
    assertEquals(java(text).definitions.map(_.path.label), Vector("A", "A.size", "A.grow(int)"))
    val module = python("def run():\n    pass\n").definitions.map(defined => defined.path.definitions.map(_.toString))
    assertEquals(module, Vector(Vector("module __main__", "function run")))
  }

  test("class diagrams of Java and Python states hold the states' classes") {
    val state = ProgrammingStateInternalRepresentation.fromRaw("class Box {\n    int size = 3;\n}\n\nclass Main {\n    public static void main(String[] args) {\n" +
      "        System.out.println(new Box().size);\n    }\n}", Java)
    assertEquals(ProgrammingStateConverter.umlDiagram(state).classes.map(_.name).sorted, Seq("Box", "Main"))
    assert(ProgrammingStateConverter.umlDiagram(state.toPythonState).classes.exists(_.name == "Box"))
  }

  test("the entry function is lowered for the block editor and raised again") {
    val program = ProgrammingState.fromRaw("def main():\n    x = 1\n    print(x)\n\nmain()\n", Python).toBeExpression.expression
      .asInstanceOf[BeStartProgram]
    val lowered = ProgrammingStateConverter.withoutEntryFunction(program)
    assertNotEquals(lowered, program)
    assertEquals(ProgrammingStateConverter.withEntryFunction(program, lowered), program)
  }

  test("what the grammar cannot read is located, in source order") {
    assert(java("class A {\n  void f( {\n").unreadable.nonEmpty)
    val stray = java("class A {\n  int x;\n} }").unreadable.head
    assertEquals((stray.startLine, stray.start), (3, 21))
    val text = "x = 1\nif x\n    y = 2\n"
    assertEquals(python(text).unreadable.map(_.text(text)), Vector("if x", "    y = 2"))
  }

  test("balance: brackets, strings and comments must close") {
    assert(java("class A { void f() { g(\"}\"); /* ) */ } }").balanced)
    assert(java("class A {\n  void f() {}\n  int\n}").balanced, "unreadable but closed")
    Seq("class A { void f() {", "f(\"open)", "/* open", "f())").foreach(text => assert(!java(text).balanced, text))
    assert(python("x = ['#', \"\"\"\n)\n\"\"\"]  # )").balanced)
    Seq("x = '''open", "f(").foreach(text => assert(!python(text).balanced, text))
  }

  test("trivia ranges hold only whitespace and closed comments") {
    val source = "  // one\n/* two */ x /* open"
    val view = java(source)
    assert(view.onlyTriviaAround(0, 18, Nil))
    assert(!view.onlyTriviaAround(0, 20, Nil), "code is not trivia")
    assert(!view.onlyTriviaAround(5, 18, Nil), "a range must contain whole comments")
    assert(!view.onlyTriviaAround(21, source.length, Nil), "an unclosed comment is not trivia")
    assert(!java("\"//\"").onlyTriviaAround(0, 4, Nil), "comment markers inside strings are code")
    val script = "# note\nx = 1\n# end"
    assert(python(script).onlyTriviaAround(0, script.length, Seq(SourceSpan(7, 12, 2, 2))))
    assert(!python(script).onlyTriviaAround(0, script.length, Nil))
  }

  test("any text is read: unfinished and invalid code yields what can be recognised") {
    Seq("", "}}}", "class", "class {", "class A { void f(", "class A { int x = ", "@@@ ### \"unterminated", "class A { void f() { } } }")
      .foreach(text => assert(java(text).declarations.classes.size <= 1, text))
    Seq("", "def", "def f(", "class :", "if x:\n", "   \t\n", "x = '''", ")))").foreach(text => assert(python(text).declarations.classes.isEmpty, text))
    assertEquals(java("class A { void f() { } } }").declarations.classes.map(_.name), Vector("A"))
  }

  test("an unfinished Java class is an owner of the state up to the next class") {
    val state = ProgrammingStateInternalRepresentation.fromRaw("class Done { }\nclass Open { void draw() {", Java)
    assertEquals(state.definedClasses.keySet, Set(BeEntityName.fromCodeString("Done"), BeEntityName.fromCodeString("Open")))
    assert(state.definedClasses(BeEntityName.fromCodeString("Open")).contains("void draw()"))
  }

  test("Python block headers without a body receive pass") {
    Seq("def draw():", "def draw():\n\nforward(1)", "while True:\n    if x:  # later\nforward(1)").foreach { text =>
      val state = ProgrammingStateInternalRepresentation.fromRaw(text, Python)
      assert(state.toString.contains("pass"), state.toString)
      assert(!state.toBeExpression.expression.subtree.exists(_.isInstanceOf[BeExpressionUnparsable]), state.toString)
    }
    assert(!ProgrammingStateInternalRepresentation.fromRaw("def broken(:\n", Python).toString.contains("pass"), "a colon inside brackets ends no header")
  }
}
