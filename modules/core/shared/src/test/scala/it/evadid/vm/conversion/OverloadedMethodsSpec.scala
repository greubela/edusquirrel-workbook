package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{English, German, Java, Python}
import it.evadid.vm.code.errors.ProgrammingConversionKind
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.layer.{PatternId, PipelineDiagnosticKind, PipelineLayer}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation
import munit.FunSuite

/** Overloaded Java methods have no shared form (the shared tree calls a function by its name alone): adjusting reports
  * each at its declaration, naming it, and a conversion blocked by one names it there, in each language.
  */
class OverloadedMethodsSpec extends FunSuite {
  private val unsupportedStatement = PipelineDiagnosticKind.AppliedPattern(PatternId("java-unsupported-statement"))

  private def state(text: String) = ProgrammingStateInternalRepresentation.fromRaw(text, Java)

  /** The overloads reading reports, each as its declaration's text and its English and German message. */
  private def reported(text: String): Vector[(String, String, String)] = {
    val read = state(text)
    ProgrammingStateConverter.read(read.raw).stepDiagnostics.filter(_.step.layer == PipelineLayer.Adjusted).flatMap(_.diagnostics)
      .filter(diagnostic => diagnostic.kind == unsupportedStatement && diagnostic.text.contains("overload"))
      .map(diagnostic => (diagnostic.location.get.span.text(read.text), diagnostic.message.getInLanguage(English), diagnostic.message.getInLanguage(German)))
  }

  private val drawing =
    """class Main {
      |  static void draw(int size) {
      |    forward(size);
      |  }
      |  static void draw() {
      |    draw(1);
      |  }
      |}""".stripMargin

  test("each overloaded method of a class is an unsupported statement of the Adjusted layer at its declaration, named in each language") {
    assertEquals(reported(drawing), Vector(
      ("static void draw(int size) {\n    forward(size);\n  }",
        "Not supported: The method draw(int) is overloaded; the shared form calls a function by its name alone.",
        "Nicht unterstützt: Die Methode draw(int) ist überladen; die gemeinsame Form ruft eine Funktion nur über ihren Namen auf."),
      ("static void draw() {\n    draw(1);\n  }",
        "Not supported: The method draw() is overloaded; the shared form calls a function by its name alone.",
        "Nicht unterstützt: Die Methode draw() ist überladen; die gemeinsame Form ruft eine Funktion nur über ihren Namen auf.")))
  }

  test("overloads in a program's class, its constructors and further methods main are reported; its start and one helper main are not") {
    val program = "class Main {\n  static void step(int a) { }\n  static void step(double b) { }\n  static void main(int a) { }\n" +
      "  static void main(double b) { }\n  public static void main(String[] args) { step(1); }\n}\n" +
      "class Box {\n  Box() { }\n  Box(int size) { }\n}\n"
    assertEquals(reported(program).map((source, english, _) => source -> english.stripPrefix("Not supported: ").takeWhile(_ != ';')), Vector(
      "Box() { }" -> "The constructor Box() is overloaded",
      "Box(int size) { }" -> "The constructor Box(int) is overloaded",
      "static void step(int a) { }" -> "The method step(int) is overloaded",
      "static void step(double b) { }" -> "The method step(double) is overloaded",
      "static void main(double b) { }" -> "The method main(double) overloads main once more"))
  }

  test("a library class keeps its overloads: it is the library's, not the program's") {
    val program = "class Main {\n  public static void main(String[] args) { Turtle.forward(1); }\n}\n\n" + KnownDependencies.turtle.definition(Java).get
    assert(program.contains("class Turtle"), program)
    assertEquals(reported(program), Vector.empty)
  }

  test("a conversion blocked by an overload names it where it is declared, in each language") {
    ProgrammingStateConverter.conversionAnalysis(state(drawing), Seq(Python)).targets(Python) match {
      case TargetConversion.Blocked(error, message) =>
        assertEquals(error.kind, ProgrammingConversionKind.UnsupportedConstruct)
        assertEquals((error.line, error.column), (Some(2), Some(3)))
        assertEquals(error.span.map(_.text(drawing)), Some("static void draw(int size) {\n    forward(size);\n  }"))
        assertEquals(message.getInLanguage(English),
          "Not supported: The method draw(int) is overloaded; the shared form calls a function by its name alone.")
        assertEquals(message.getInLanguage(German),
          "Nicht unterstützt: Die Methode draw(int) ist überladen; die gemeinsame Form ruft eine Funktion nur über ihren Namen auf.")
      case other => fail(s"the overloads block the conversion: $other")
    }
  }
}
