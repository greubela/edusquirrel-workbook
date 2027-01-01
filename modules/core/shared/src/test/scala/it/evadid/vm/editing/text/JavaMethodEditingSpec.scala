package it.evadid.vm.editing.text

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}

import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.FunctionDeclaration
import munit.FunSuite
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.dependencies.KnownDependencies

class JavaMethodEditingSpec extends FunSuite {

  import JavaMethodEditing.*

  private def parameterList(function: FunctionDeclaration): String =
    function.parameters.map(parameter => s"${parameter.typeText.getOrElse("")} ${parameter.name}").mkString(", ")

  /** The `main` the program `source` starts at ([[ProgramEntryPoint.java]]), relative to its class's source. */
  private def initialMethod(source: String): Option[FunctionDeclaration] =
    ProgramEntryPoint.java(ProgrammingStateTextBased.fromRaw(source, Java)) match {
      case ProgramEntryPoint.Java.Method(_, function) => Some(function)
      case _ => None
    }

  /** Asserts that `source` selects the static `Program.main` with the given text and parameters. */
  private def assertMainSelected(source: String, expectedMain: String, expectedParameters: String): Option[FunctionDeclaration] = {
    val selected = initialMethod(source)
    assertEquals(
      selected.map(function => (function.owner.getOrElse(""), function.name, function.returnType, parameterList(function))),
      Some(("Program", "main", Some("void"), expectedParameters))
    )
    assert(selected.exists(function => function.span.end <= source.length))
    assertEquals(selected.map(function => source.substring(function.span.start, function.span.end)), Some(expectedMain))
    selected
  }

  test("discovers classes and direct member functions without matching comments or strings") {
    val source =
      """package example;
        |class First {
        |  String note = "class Fake { void nope() {} }";
        |  // public void commentedOut() {}
        |  public int add(int left, int right) {
        |    return left + right;
        |  }
        |}
        |class Second {
        |  public void run() {}
        |}
        |""".stripMargin

    val classes = JavaMethodEditing.discover(source)

    assertEquals(classes.map(_.name), Vector("First", "Second"))
    assertEquals(classes.head.functions.map(_.name), Vector("add"))
    assertEquals(classes.head.functions.head.returnType, Some("int"))
    assertEquals(parameterList(classes.head.functions.head), "int left, int right")
    assertEquals(classes(1).functions.map(_.name), Vector("run"))
  }

  test("a library class is not listed as a student class, even an older or edited copy") {
    // A downloaded project holds the library class; pasted back, it is the library, recognized by its name.
    val source = ProgrammingState.fromRaw("from turtle import *\n\nforward(10)", AppLanguage.Python).toJavaCode + "\n\n" + (KnownDependencies.turtle.delivered(AppLanguage.Java).head.text)
    assert(source.contains("class Turtle {"), source)
    assertEquals(JavaMethodEditing.discover(source).map(_.name), Vector("Main"))
    val edited = source.replace("move(distance);", "move(2 * distance);")
    assertEquals(JavaMethodEditing.discover(edited).map(_.name), Vector("Main"))
  }

  test("adding a function preserves a parseable full Java program") {
    val edited = "class Example {\n  public int sum(int left, int right) {\n    return left + right;\n  }\n  public void keep() {}\n}\n"
    val afterEdit = JavaMethodEditing.discover(edited).head
    val withNewFunction = JavaStructureWriter.insertMethod(
      edited,
      afterEdit,
      "public void reset() {\n    \n  }"
    )

    assert(JavaMethodEditing.parses(edited))
    assert(JavaMethodEditing.parses(withNewFunction))
    assert(!JavaMethodEditing.parses("class Example {"))
    assertEquals(
      JavaMethodEditing.discover(withNewFunction).head.functions.map(_.name),
      Vector("sum", "keep", "reset")
    )
  }

  test("function declarations include static only when selected and remain parseable") {
    List(true, false).foreach { isStatic =>
      val declaration = JavaStructureWriter.methodDeclaration(returnType = "void", name = "draw",
        parameters = "int distance", isStatic = isStatic)
      val modifiers = if isStatic then "public static" else "public"
      assertEquals(declaration, s"$modifiers void draw(int distance) {\n    \n  }")
      val parsed = ProgrammingStateConverter.source(s"class Drawing { $declaration }", Java)
      assert(parsed.unreadable.isEmpty, parsed.unreadable.toString)
      val Vector(clazz) = parsed.declarations.classes: @unchecked
      val Vector(method) = clazz.functions: @unchecked
      assertEquals(method.name, "draw")
      assertEquals(method.parameters.map(_.name), Vector("distance"))
      assertEquals((method.modifiers.visibility, method.modifiers.isStatic), (BeVisibility.Public, isStatic))
    }
  }

  test("inserting static and instance declarations preserves surrounding source and separators") {
    val original = "// \ud83d\ude42 unchanged\nclass Drawing {\n\tpublic static void main(String[] args) {}\n\tprivate void keep() {}\n\t \n}  \t\n\nclass Other { public void keepOther() {} }\n\t "
    for {
      separator <- List("\n", "\r\n", "\r")
      isStatic <- List(true, false)
    } {
      val source = original.replace("\n", separator)
      val clazz = discover(source).head
      val declaration = JavaStructureWriter.methodDeclaration(returnType = "void", name = "draw",
        parameters = "double distance", isStatic = isStatic)
      val inserted = JavaStructureWriter.insertMethod(source, clazz, declaration)
      val normalized = declaration.replace("\n", separator)
      assertEquals(inserted, source.substring(0, clazz.body.end) + separator + "  " + normalized + separator + source.substring(clazz.body.end))
      assert(parses(inserted))
      assertEquals(discover(inserted).head.functions.map(_.name), Vector("main", "keep", "draw"))
      assertEquals(discover(inserted).map(_.name), Vector("Drawing", "Other"))
    }
  }

  test("comment discovery handles LF, CRLF and CR without changing source offsets") {
    val source = "class Example {\n  // public void fake() {}\n  public void edit() { String value = \"}\"; }\n}\n"
    List("\n", "\r\n", "\r").foreach { separator =>
      val code = source.replace("\n", separator)
      val classes = discover(code)
      assertEquals(classes.map(_.name), Vector("Example"), clue = separator)
      assertEquals(classes.head.functions.map(_.name), Vector("edit"), clue = separator)
      val method = classes.head.functions.head
      assertEquals(code.substring(method.span.start, method.span.end), "public void edit() { String value = \"}\"; }")
      assert(parses(code), clue = separator)
    }
  }

  test("the program's start is its static main, with its exact source range") {
    val expectedMain = "public static void main(String[] args) {\n    helper();\n  }"
    val source =
      "class Program {\n" +
        "  public static void helper() { int value = 1; }\n" +
        s"  $expectedMain\n" +
        "  private int untouched() { return 7; }\n" +
        "}"

    assertMainSelected(source, expectedMain, "String[] args")
  }

  test("there is no start without a static main or in an unfinished class") {
    List(
      "class Program { public void helper() {} }",
      "class Program { public static void main(String[] args) {}",
      "class Program { public static void main(String[] args) {} /* unclosed"
    ).foreach(source => assertEquals(initialMethod(source), None, clue = source))
  }

  test("the start after a helper matches discovery from the complete fresh source") {
    val source =
      "class Program {\r\n" +
        "  public String helper() { return \"class Fake { void main() {} }\"; }\r\n" +
        "  public static void main(String[] args) {\r\n" +
        "    helper();\r\n" +
        "  }\r\n" +
        "}"
    val discoveredMain = discover(source).flatMap(_.functions).filter(_.name == "main")

    assertEquals(discoveredMain.length, 1)
    assertEquals(initialMethod(source), discoveredMain.headOption)
    assertEquals(
      initialMethod(source).map(function => source.substring(function.span.start, function.span.end)),
      Some("public static void main(String[] args) {\r\n    helper();\r\n  }")
    )
  }

  test("the start accepts qualified String arrays, modifier order and parameter names") {
    List(
      (
        "class Program { public static void main(java.lang.String[] arguments) {} }",
        "public static void main(java.lang.String[] arguments) {}",
        "java.lang.String[] arguments"
      ),
      (
        "class Program { static final public void main(String [ ] argumente) {} }",
        "static final public void main(String [ ] argumente) {}",
        "String[] argumente"
      ),
      (
        "class Program { static public void main(java.lang.String [ ] _args) {} }",
        "static public void main(java.lang.String [ ] _args) {}",
        "java.lang.String[] _args"
      )
    ).foreach { case (source, expectedMain, expectedParameters) =>
      assertMainSelected(source, expectedMain, expectedParameters)
    }
  }

  test("annotated and generic methods are discovered through their outline; unclosed classes declare nothing") {
    val source = "class Shape {\n  @Override\n  public String toString() { return \"shape\"; }\n  <T> T same(T value) { return value; }\n}\n"
    val functions = discover(source).head.functions
    assertEquals(functions.map(_.name), Vector("toString", "same"))
    assert(functions.head.code.startsWith("@Override"), functions.head.code)
    assertEquals(discover("class Open {\n  void f() {}\n"), Vector.empty)
  }

}

