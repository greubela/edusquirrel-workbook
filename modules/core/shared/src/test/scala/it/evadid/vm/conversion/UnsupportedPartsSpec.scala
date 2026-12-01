package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.code.errors.BeExpressionUnsupported
import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import munit.FunSuite

/** Readable code the shared expression cannot represent converts with the smallest statement or expression that has no
  * shared form as an unsupported part; only unreadable syntax fails the conversion.
  */
class UnsupportedPartsSpec extends FunSuite {
  private def parts(expression: it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression) =
    expression.expression.subtree.collect { case part: BeExpressionUnsupported => part.originalSource -> part.reason }.toList

  private def java(source: String, mainIsModule: Boolean = true) =
    parts(SourceParsing.parse(source, SourceLanguage.Java).parsed(mainIsModule = mainIsModule).fold(error => throw error, _.expression))

  private def module(members: String, body: String) =
    s"class Main {\n$members\n    public static void main(String[] args) {\n$body\n    }\n}\n"

  private def assertParts(found: List[(String, String)], expected: (String, String)*): Unit = {
    assertEquals(found.map(_._1), expected.map(_._1).toList)
    found.zip(expected).foreach { case ((_, reason), (_, part)) => assert(reason.contains(part), s"$reason should mention $part") }
  }

  test("a local hiding a module field is unsupported where it is declared and used") {
    assertParts(java(module("    static int n = 7;", "        int n = 5;\n        System.out.println(n);\n        System.out.println(Main.n);")),
      "int n = 5;" -> "hides a module field", "n" -> "hides a module field", "Main.n" -> "hides a module field")
  }

  test("program arguments and extra methods main are unsupported; the rest of the class converts") {
    assertParts(java(module("", "        for (String word : args) { System.out.println(word); }\n        System.out.println(1);")),
      "args" -> "Program arguments")
    val overloaded = "class Main {\n    static void main(int a) { }\n    static void main(double b) { }\n" +
      "    public static void main(String[] args) { System.out.println(1); }\n}\n"
    assertParts(java(overloaded), "static void main(double b) { }" -> "only one method main besides")
    assertParts(java(overloaded, mainIsModule = false), overloaded.trim -> "only one method main")
  }

  test("instance members beside static ones in the program's class are unsupported members") {
    assertParts(java(module("    int size;\n    void grow() { size++; }", "        System.out.println(1);")),
      "int size;" -> "Instance members", "void grow() { size++; }" -> "Instance members")
  }

  test("types and arrays without a shared form are unsupported at their declaration or creation") {
    assertParts(java(module("    static int count(char c) { return 1; }", "        String[] names = new String[2];\n        System.out.println(1);")),
      "static int count(char c) { return 1; }" -> "char", "new String[2]" -> "null items")
  }

  test("calls that cannot be bound keep their source") {
    val classes = "class Box {\n    int size;\n    void grow() { }\n    static Box make() { return new Box(); }\n}\n"
    val found = java(classes + module("", "        Box box = Box.make();\n        box.shrink();\n        Box.grow();\n" +
      "        box.grow(3);\n        Crate crate = new Crate();"))
    assertParts(found, "box.shrink()" -> "has no method 'shrink'", "Box.grow()" -> "needs an object",
      "box.grow(3)" -> "expects 0 arguments", "new Crate()" -> "is not defined")
  }

  test("a Python method without self is an unsupported class; the rest of the program converts") {
    val state = ProgrammingState.fromRaw("class Box:\n    def grow(size):\n        pass\n\nprint(1)\n", Python)
    assertParts(parts(state.toBeExpression), "class Box:\n    def grow(size):\n        pass" -> "explicit self parameter")
    assert(state.toBeExpression.toPythonCode.contains("print(1)"))
  }

  test("unreadable Java is an unparsable part that keeps its text, as in Python; it has no form in another language") {
    val state = ProgrammingState.fromRaw(module("", "        System.out.println(1"), Java)
    assert(state.toBeExpression.expression.subtree.exists {
      case part: it.evadid.vm.code.errors.BeExpressionUnparsable => part.originalSource.contains("System.out.println(1")
      case _ => false
    })
    assert(state.convertToLanguage(Python).finalState.isEmpty)
  }
}
