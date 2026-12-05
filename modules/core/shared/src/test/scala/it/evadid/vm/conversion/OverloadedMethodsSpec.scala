package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{English, German, Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction}
import it.evadid.vm.code.errors.{BeExpressionUnsupported, ProgrammingConversionKind}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.layer.{PatternId, PipelineDiagnosticKind, PipelineLayer}
import it.evadid.workbook.interactions.programming.state.*
import munit.FunSuite

/** The shared tree tells overloads apart by their number of parameters, as `BeDefineFunction`'s equality does: Java's
  * overloads of different numbers of parameters read as distinct functions and methods, each call binding to the one of
  * its number of arguments. Writing Python names them apart, with a warning, and they stay apart; Snap's blocks differ
  * in their inputs.
  * Overloads with as many parameters, and constructor overloads, have no shared form.
  */
class OverloadedMethodsSpec extends FunSuite {
  private val unsupportedStatement = PipelineDiagnosticKind.AppliedPattern(PatternId("java-unsupported-statement"), relevant = true)

  private def state(text: String, language: ProgrammingLanguage = Java) = ProgrammingState.fromRaw(text, language, KnownDependencies.libraries)

  private def converted(state: ProgrammingState, language: ProgrammingLanguage): ProgrammingState = {
    val result = ProgrammingStateConverter.convertToLanguage(state, language)
    assert(!result.losesFunctionality, s"$language lost functionality: ${result.messages}\n$state")
    result.toOption.getOrElse(fail(s"no $language state for\n$state\n${result.messages}"))
  }

  /** The functions and methods the expression defines, as name and number of parameters. */
  private def defined(state: ProgrammingState): Vector[(String, Int)] = state.toBeExpression.expression.subtree.collect {
    case definition: BeDefineFunction if definition.functionTypeInfo.isNamed.nonEmpty =>
      definition.functionTypeInfo.displayName.universalInterpretation() -> definition.inputs.size
  }

  private val drawing =
    """class Main {
      |    static void draw(int size) {
      |        Turtle.forward(size);
      |    }
      |
      |    static void draw() {
      |        draw(5);
      |    }
      |
      |    static int area(int a, int b) {
      |        return a * b;
      |    }
      |
      |    static int area(int a) {
      |        return area(a, a);
      |    }
      |
      |    public static void main(String[] args) {
      |        draw();
      |        draw(area(2));
      |        System.out.println(area(3, 4));
      |    }
      |}
      |""".stripMargin

  private val shapes =
    """class Shape {
      |    int size;
      |
      |    Shape(int size) {
      |        this.size = size;
      |    }
      |
      |    int area() {
      |        return size * size;
      |    }
      |
      |    int area(int factor) {
      |        return area() * factor;
      |    }
      |}
      |
      |class Main {
      |    public static void main(String[] args) {
      |        Shape shape = new Shape(3);
      |        System.out.println(shape.area(2) + shape.area());
      |    }
      |}
      |""".stripMargin

  test("overloads of different numbers of parameters are distinct functions and methods; each call binds to its number of arguments") {
    val functions = state(drawing)
    assertEquals(defined(functions).filter((name, _) => name == "draw" || name == "area").sorted, Vector("area" -> 1, "area" -> 2, "draw" -> 0, "draw" -> 1))
    val calls = functions.toBeExpression.expression.subtree.collect { case call: BeFunctionCall if call.funcDef.functionTypeInfo.displayName
      .universalInterpretation() == "area" => call.arguments.size -> call.funcDef.inputs.size }
    assert(calls.nonEmpty && calls.forall(_ == _), calls)
    assertEquals(functions.toBeExpression.programExecution.stdout, "12\n")
    assertEquals(functions.toBeExpression.turtleCommandExecutionInfo.completedCommands.map(_.args), List(Seq(5.0), Seq(4.0)))
    val methods = state(shapes).toBeExpression.expression.subtree.collect { case owner: BeDefineClass if owner.name.universalInterpretation() == "shape" =>
      owner.methods.map(method => method.functionTypeInfo.isNamed.map(_.universalInterpretation()) -> method.inputs.size) }
    assertEquals(methods, Vector(List(None -> 1, Some("area") -> 0, Some("area") -> 1)))
    assertEquals(state(shapes).toBeExpression.expression.subtree.collect { case unsupported: BeExpressionUnsupported => unsupported }, Vector.empty)
  }

  test("Java → BeExpression → Python → BeExpression → Java: Python names the overloads apart, and they stay apart") {
    for text <- Seq(drawing, shapes) do {
      val java = converted(state(text).toBeExpression, Java)
      val python = converted(java.toBeExpression, Python).asInstanceOf[ProgrammingStateTextBased]
      val back = converted(python.toBeExpression, Java)
      // The Python text is the state: its functions are named apart, and Java writes them so.
      assertEquals(ProgrammingStateTextBased.fromRaw(python.moduleTexts.head, Python, python.availableDependencies).toBeExpression.expression, python.toBeExpression.expression)
      assertEquals(back.toString, converted(python.toBeExpression, Java).toString)
      // A second trip changes nothing more.
      val again = converted(converted(back.toBeExpression, Python).toBeExpression, Java)
      assertEquals(again.toString, back.toString)
      assertEquals(python.toBeExpression.programExecution.stdout, java.toBeExpression.programExecution.stdout)
    }
    val python = converted(state(drawing).toBeExpression, Python).asInstanceOf[ProgrammingStateTextBased]
    assert(python.moduleTexts.head.contains("def draw_1(size: int):\n    turtle.forward(size)\ndef draw():\n    draw_1(5)\ndef area_2(a: int, b: int) -> int:"), python.moduleTexts.head)
    assertEquals(defined(python).filter((name, _) => name.startsWith("draw") || name.startsWith("area")).sorted,
      Vector("area" -> 1, "area_2" -> 2, "draw" -> 0, "draw_1" -> 1))
    val back = converted(python.toBeExpression, Java).toString
    assert(back.contains("static void draw1(int size)") || back.contains("static void draw_1(int size)"), back)
    val methods = converted(state(shapes).toBeExpression, Python).asInstanceOf[ProgrammingStateTextBased]
    assert(methods.moduleTexts.head.contains("    def area_1(self, factor: int) -> int:\n        return self.area() * factor") &&
      methods.moduleTexts.head.contains("print(shape.area_1(2) + shape.area())"), methods.moduleTexts.head)
  }

  test("converting to Python notes each overload it names apart, in each language") {
    ProgrammingStateConverter.conversionAnalysis(state(drawing).toJavaState, Seq(Python)).targets(Python) match {
      case TargetConversion.WithChanges(changes) =>
        val renamed = changes.filter(change => change.layer == PipelineLayer.Writing && change.message.getInLanguage(English).startsWith("Python defines"))
        assertEquals(renamed.map(_.message.getInLanguage(English)), Vector(
          "Python defines one function per name: the overload draw(size) is written as draw_1 and stays so.",
          "Python defines one function per name: the overload area(a, b) is written as area_2 and stays so."))
        assertEquals(renamed.head.message.getInLanguage(German),
          "Python definiert eine Funktion je Namen: die Überladung draw(size) wird als draw_1 geschrieben und bleibt es.")
        assert(renamed.forall(_.kind == PipelineDiagnosticKind.AppliedPattern(PatternId("python-overloads-renamed"), relevant = true)), renamed)
        assert(renamed.forall(_.step.value == "python-overloads-renamed"), renamed)
      case other => fail(s"Python converts with its names: $other")
    }
  }

  test("Java → BeExpression → Snap → BeExpression → Java: each overload is a block of its own inputs, its types kept by name and inputs") {
    val java = converted(state(drawing).toBeExpression, Java)
    val snap = converted(java.toBeExpression, SnapLanguage).asInstanceOf[ProgrammingStateSnapStructured]
    val xml = snap.toSnapXml
    assert(Seq("<block-definition s=\"draw %size\"", "<block-definition s=\"draw\"", "<block-definition s=\"area %a %b\"",
      "<block-definition s=\"area %a\"", "<custom-block s=\"draw %n\">").forall(xml.contains), xml)
    assertEquals(snap.metaInformation.functions.keySet, Set("draw/0", "draw/1", "area/1", "area/2"))
    assertEquals(snap.toBeExpression.expression, java.toBeExpression.expression)
    assertEquals(converted(snap.toBeExpression, Java).toString, java.toString)
  }

  test("the program behaves alike in each language's form") {
    val java = state(drawing)
    val forms = Seq(Java, Python, SnapLanguage).map(language => converted(java.toBeExpression, language).toBeExpression)
    forms.foreach { form =>
      assertEquals(form.programExecution.stdout, "12\n")
      assertEquals(form.turtleCommandExecutionInfo.completedCommands, java.toBeExpression.turtleCommandExecutionInfo.completedCommands)
    }
  }

  /** The overloads reading reports, each as its declaration's text and its English and German message. */
  private def reported(text: String): Vector[(String, String, String)] = {
    val read = ProgrammingStateTextBased.fromRaw(text, Java)
    ProgrammingStateConverter.read(read).stepDiagnostics.filter(_.step.layer == PipelineLayer.Adjusted).flatMap(_.diagnostics)
      .filter(diagnostic => diagnostic.kind == unsupportedStatement && diagnostic.text.contains("overload"))
      .map(diagnostic => (diagnostic.location.get.span.text(read.moduleTexts.head), diagnostic.message.getInLanguage(English), diagnostic.message.getInLanguage(German)))
  }

  private val sameArity =
    """class Main {
      |  static double area(int side) {
      |    return side * side;
      |  }
      |  static double area(double side) {
      |    return side * side;
      |  }
      |}""".stripMargin

  test("overloads with as many parameters are unsupported statements of the Adjusted layer at their declarations, named in each language") {
    assertEquals(reported(sameArity), Vector(
      ("static double area(int side) {\n    return side * side;\n  }",
        "Not supported: The method area(int) has an overload with as many parameters; the shared form tells overloads apart by their number of parameters alone.",
        "Nicht unterstützt: Die Methode area(int) hat eine Überladung mit ebenso vielen Parametern; die gemeinsame Form unterscheidet Überladungen allein an der Zahl ihrer Parameter."),
      ("static double area(double side) {\n    return side * side;\n  }",
        "Not supported: The method area(double) has an overload with as many parameters; the shared form tells overloads apart by their number of parameters alone.",
        "Nicht unterstützt: Die Methode area(double) hat eine Überladung mit ebenso vielen Parametern; die gemeinsame Form unterscheidet Überladungen allein an der Zahl ihrer Parameter.")))
  }

  test("constructor overloads and helper methods main of as many parameters are reported; the start and other overloads are not") {
    val program = "class Main {\n  static void step(int a) { }\n  static void step(int a, int b) { }\n  static void main(int a) { }\n" +
      "  static void main(double b) { }\n  static void main() { }\n  public static void main(String[] args) { step(1); }\n}\n" +
      "class Box {\n  Box() { }\n  Box(int size) { }\n}\n"
    assertEquals(reported(program).map((source, english, _) => source -> english.stripPrefix("Not supported: ").takeWhile(_ != ';')), Vector(
      "Box() { }" -> "The constructor Box() is overloaded",
      "Box(int size) { }" -> "The constructor Box(int) is overloaded",
      "static void main(int a) { }" -> "The method main(int) has an overload with as many parameters",
      "static void main(double b) { }" -> "The method main(double) has an overload with as many parameters"))
  }

  test("a library class keeps its overloads: it is the library's, not the program's") {
    val program = "class Main {\n  public static void main(String[] args) { Turtle.forward(1); }\n}\n\n" + KnownDependencies.turtle.definition(Java).get
    assert(program.contains("class Turtle"), program)
    assertEquals(reported(program), Vector.empty)
  }

  test("a conversion blocked by an overload with as many parameters names it where it is declared, in each language") {
    ProgrammingStateConverter.conversionAnalysis(ProgrammingStateTextBased.fromRaw(sameArity, Java), Seq(Python)).targets(Python) match {
      case TargetConversion.Blocked(error, message) =>
        assertEquals(error.kind, ProgrammingConversionKind.UnsupportedConstruct)
        assertEquals((error.line, error.column), (Some(2), Some(3)))
        assertEquals(error.span.map(_.text(sameArity)), Some("static double area(int side) {\n    return side * side;\n  }"))
        assertEquals(message.getInLanguage(English),
          "Not supported: The method area(int) has an overload with as many parameters; the shared form tells overloads apart by their number of parameters alone.")
        assertEquals(message.getInLanguage(German),
          "Nicht unterstützt: Die Methode area(int) hat eine Überladung mit ebenso vielen Parametern; die gemeinsame Form unterscheidet Überladungen allein an der Zahl ihrer Parameter.")
      case other => fail(s"the overloads block the conversion: $other")
    }
  }

  test("Python defining a function again with another number of parameters replaces it: that definition has no shared form") {
    val text = "def f(a):\n    return a\n\ndef f(a, b):\n    return a + b\n\nprint(f(1, 2))\n"
    val read = ProgrammingStateTextBased.fromRaw(text, Python)
    val adjusted = ProgrammingStateConverter.read(read).stepDiagnostics.filter(_.step.layer == PipelineLayer.Adjusted).flatMap(_.diagnostics)
      .filter(_.kind == PipelineDiagnosticKind.AppliedPattern(PatternId("python-unsupported-statement"), relevant = true))
    assertEquals(adjusted.map(diagnostic => diagnostic.location.get.span.text(text) -> diagnostic.text), Vector(
      "def f(a, b):\n    return a + b" -> ("Not supported: Python replaces the function f defined before by this one; the shared form keeps " +
        "functions of one name and other numbers of parameters as overloads.")))
    assertEquals(defined(state(text, Python)), Vector("f" -> 1))
  }
}
