package it.evadid.vm.conversion

import it.evadid.vm.diagnostics.DiagnosticKind
import it.evadid.vm.state.ProgramFixtures.drawing

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.vm.state.*
import it.evadid.vm.conversion.layer.PipelineLayer
import it.evadid.core.datastructures.language.MapTexts.getInLanguage
import munit.FunSuite

class ConversionDiagnosticsSpec extends FunSuite {
  test("conversion failures retain diagnostic categories and positions as values") {
    val result = ProgrammingStateConverter.convertToLanguage(ProgramFixtures.java("class Main {\n public static void main(String[] args) {\n Turtle.forward(;\n }\n}"), Python)
    assertEquals(result.toOption, None)
    assert(result.losesFunctionality)
    val error = result.failure.getOrElse(fail("the failure is reported"))
    assertEquals(error.kind, DiagnosticKind.Unreadable)
    assert(error.location.nonEmpty)
  }

  test("a class defined again replaces the earlier definition, as in Python, when raw source is read") {
    val source = ProgramFixtures.python("class Counter:\n    value: float = 1\nclass Counter:\n    value: float = 2\n")
    val target = source.toBeExpression.toPythonState
    assertEquals(target.definedClasses.size, 1)
    assert(target.toString.contains("= 2"), target)
    assert(!target.toString.contains("= 1"), target)
  }

  test("nested classes stay in their function and calls still bind to them") {
    val source = ProgramFixtures.python("def build() -> Inner:\n    class Inner:\n        def read(self) -> float:\n            return 3\n    return Inner()\ninstance = build()\nresult = instance.read()\n")
    val normalized = source.toBeExpression.toPythonState
    assert(normalized.toPythonCode.contains("    class Inner:"), normalized.toPythonCode)
    assert(normalized.toPythonCode.contains("return Inner()"), normalized.toPythonCode)
    assertEquals(normalized.toJavaState.toPythonState, normalized)
  }

  test("class signatures are available before any class body is bound") {
    val source = ProgramFixtures.python("class Factory:\n    @staticmethod\n    def make() -> Item:\n        return Item(3)\nclass Item:\n    def __init__(self, value: float):\n        self.value = value\nitem = Factory.make()\n")
    val normalized = source.toBeExpression.toPythonState
    assertEquals(normalized.toJavaState.toPythonState, normalized)
  }
  test("Java Main preserves initialization order relative to other module statements") {
    val source = ProgramFixtures.python("from turtle import *\n\nx = 1\nforward(x)\nx = 5\ny = x + 1\nforward(y)\n")
    val java = ProgrammingStateConverter.convertToLanguage(source, Java).toOption.get
    val expected = drawing(source)
    assertEquals(drawing(java), expected)
    assertEquals(drawing(java.toPythonState), expected)
  }

  test("module helpers observe global assignments in source order") {
    val source = ProgramFixtures.python("from turtle import *\n\nx = 1\ndef report():\n    forward(x)\nx = 6\nreport()\n")
    val java = ProgrammingStateConverter.convertToLanguage(source, Java).toOption.get
    assertEquals(drawing(java),
      drawing(source))
  }

  test("a conversion reports reading's patterns by layer, each with its pattern id, and no loss for Java's integers") {
    val source = ProgramFixtures.java("class Main {\n  public static void main(String[] args) {\n    int i = 0;\n    i += 2;\n    i++;\n  }\n}")
    val result = ProgrammingStateConverter.convertToLanguage(source, Python)
    val layers = result.byLayer.map((layer, steps) => layer -> steps.map(_.step.id.value))
    assert(layers.contains(PipelineLayer.Normalized -> Vector("java-normalize", "java-move-main-methods-to-global-code")), layers)
    assertEquals(result.appliedPatterns.map(_.patternId.value).filter(_.startsWith("java-")).distinct,
      Vector("java-compound-assignment", "java-increment", "java-move-main-methods-to-global-code"))
    assert(!result.losesFunctionality, result.messages.toString)
  }

  test("a Java character literal is read as a text, which each literal reports unless it stays in an unsupported part") {
    val source = ProgramFixtures.java("class Main {\n  public static void main(String[] args) {\n    System.out.println('a' + 1);\n    char c = 'b';\n    String s = \"x\" + 'c';\n  }\n}")
    val reading = ProgrammingStateConverter.read(source).appliedPatterns.filter(_.patternId.value == "java-character-literal-to-text")
    assertEquals(reading.map(applied => applied.relevant -> applied.location.map(_.span.startLine)), Vector(true -> Some(3), true -> Some(5)))
  }

  test("each frontend lists its patterns per layer in the order they apply") {
    assertEquals(ProgrammingStateConverter.readingPatterns(Java).map(layer => layer.layer -> layer.patterns.map(_.id.value)), Vector(
      PipelineLayer.Normalized -> Vector("java-compound-assignment", "java-increment", "java-array-brackets-after-name",
        "java-redundant-parentheses-left-out", "java-throws-clauses-left-out", "java-lift-nested-methods", "java-private-members-of-nested-classes-opened", "java-move-main-methods-to-global-code"),
      PipelineLayer.Adjusted -> Vector("java-loop-over-characters", "java-text-comparisons-to-operators", "java-non-counting-for-to-while", "java-unsupported-statement", "java-unsupported-expression",
        "java-character-literal-to-text"),
      PipelineLayer.LanguageIndependent -> Vector("error-classes-read-java", "intrinsics-read-java", "neutral-while-to-counting-for"),
      PipelineLayer.BeExpression -> Vector("whole-literal-to-decimal-literal", "conversion-to-own-type-left-out", "class-name-capitalized", "java-counting-loop-bound",
        "java-widening-cast-left-out", "java-whole-division-written-otherwise", "java-empty-check-to-comparison", "java-override-written", "java-super-constructor-written", "java-abstract-without-methods-left-out", "java-error-shown-by-message")))
    assertEquals(ProgrammingStateConverter.readingPatterns(Python).head.patterns.map(_.id.value),
      Vector("python-augmented-assignment", "python-comparison-chain", "python-f-string-to-concatenation", "python-redundant-parentheses-left-out", "python-remove-main-guard", "python-imported-names-in-full", "python-print-to-error-stream",
        "python-method-without-self-is-static"))
    assertEquals(ProgrammingStateConverter.readingPatterns(SnapLanguage).map(layer => layer.layer -> layer.patterns.map(_.id.value)), Vector(
      PipelineLayer.Normalized -> Vector("snap-variable-getter"),
      PipelineLayer.Adjusted -> Vector("snap-intrinsic-helper-definitions", "snap-timed-speech", "snap-comparison-chain",
        "snap-unsupported-block"),
      PipelineLayer.LanguageIndependent -> Vector("snap-green-flag-scripts-in-order", "intrinsics-read-snap", "neutral-while-to-counting-for"),
      PipelineLayer.BeExpression -> Vector("whole-literal-to-decimal-literal", "conversion-to-own-type-left-out", "class-name-capitalized")))
  }

  test("every pattern declares whether its change is relevant: all but those whose source looks the same written back") {
    val relevance = Seq(Java, Python, SnapLanguage).flatMap(ProgrammingStateConverter.readingPatterns).flatMap(_.patterns)
      .map(pattern => pattern.id.value -> pattern.relevant).toMap
    assertEquals(relevance, Map(
      "java-compound-assignment" -> true, "java-increment" -> true, "java-array-brackets-after-name" -> true,
      "java-lift-nested-methods" -> true, "java-move-main-methods-to-global-code" -> false,
      "java-redundant-parentheses-left-out" -> true, "java-loop-over-characters" -> true, "java-text-comparisons-to-operators" -> true, "java-non-counting-for-to-while" -> true, "java-counting-loop-bound" -> true, "java-widening-cast-left-out" -> true, "java-whole-division-written-otherwise" -> true, "java-empty-check-to-comparison" -> true, "java-override-written" -> true, "java-super-constructor-written" -> true, "java-abstract-without-methods-left-out" -> true, "python-super-constructor-written" -> true, "python-abstract-without-methods-left-out" -> true, "java-unsupported-statement" -> true, "java-character-literal-to-text" -> true, "java-unsupported-expression" -> true,
      "java-throws-clauses-left-out" -> true, "java-private-members-of-nested-classes-opened" -> true, "error-classes-read-java" -> true, "intrinsics-read-java" -> true, "java-error-shown-by-message" -> true,
      "python-augmented-assignment" -> true, "python-comparison-chain" -> true, "python-f-string-to-concatenation" -> true, "python-redundant-parentheses-left-out" -> true, "python-remove-main-guard" -> true,
      "python-print-to-error-stream" -> false, "python-method-without-self-is-static" -> true, "python-unsupported-statement" -> true, "python-unsupported-expression" -> true,
      "error-classes-read-python" -> true, "intrinsics-read-python" -> true,
      "snap-variable-getter" -> false, "snap-intrinsic-helper-definitions" -> false, "snap-timed-speech" -> true, "snap-comparison-chain" -> true,
      "snap-unsupported-block" -> true, "snap-green-flag-scripts-in-order" -> true, "intrinsics-read-snap" -> true,
      "neutral-while-to-counting-for" -> true, "whole-literal-to-decimal-literal" -> true, "conversion-to-own-type-left-out" -> true,
      "class-name-capitalized" -> true, "python-variable-type-written" -> true, "python-signature-types-written" -> true,
      "python-attribute-type-written" -> true, "python-position-written-with-length" -> true, "python-imported-names-in-full" -> true))
    val applied = ProgrammingStateConverter.convertToLanguage(
        ProgrammingState.fromRaw("class Main {\n  public static void main(String[] args) {\n    int i = 0;\n    i++;\n  }\n}", Java), Python)
      .appliedPatterns.filter(_.patternId.value.startsWith("java-"))
    assertEquals(applied.map(pattern => pattern.patternId.value -> pattern.relevant),
      Vector("java-increment" -> true, "java-move-main-methods-to-global-code" -> false), "applications carry their pattern's flag")
  }

  test("a negative position of a variable is reported as written with the length, each where it stands") {
    val python = ProgrammingState.fromRaw("xs = [1, 2]\nt = 'ISBN'\nprint(xs[-1])\nprint(t[-3:-1], [1, 2][-1])\nxs.pop(-2)\n", Python)
    val reported = ProgrammingStateConverter.convertToLanguage(python, Java).diagnostics.filter(_.kind match {
      case DiagnosticKind.AppliedPattern(pattern, _) => pattern.value == "python-position-written-with-length"
      case _ => false
    })
    assertEquals(reported.map(report => report.location.map(_.span.startLine) -> report.message.getInLanguage(English).takeWhile(_ != '.')), Vector(
      Some(3) -> "The position -1 is written with the length: len(…) - 1", Some(4) -> "The position -3 is written with the length: len(…) - 3",
      Some(4) -> "The position -1 is written with the length: len(…) - 1", Some(5) -> "The position -2 is written with the length: len(…) - 2"))
  }

  test("a Java for loop that does not count is reported where it stands as the while loop it becomes") {
    val source = ProgramFixtures.java("class Main {\n  public static void main(String[] args) {\n    for (int i = 0; i != 3; i++) {\n      Turtle.forward(10);\n    }\n" +
      "    for (int j = 0; j < 3; j++) {\n      Turtle.forward(10);\n    }\n  }\n}")
    val python = ProgrammingStateConverter.convertToLanguage(source, Python)
    val reading = python.appliedPatterns.filter(_.patternId.value == "java-non-counting-for-to-while")
    assertEquals(reading.map(applied => applied.relevant -> applied.location.map(_.span.startLine)), Vector(true -> Some(3)), "only the loop that does not count")
    val written = python.toOption.get.toString
    assert(written.contains("while i != 3"), written)
  }
}
