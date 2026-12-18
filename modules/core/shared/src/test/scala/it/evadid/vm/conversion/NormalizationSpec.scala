package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{English, Python}
import it.evadid.vm.conversion.layer.PipelineDiagnosticKind
import it.evadid.vm.state.ProgrammingStateTextBased
import munit.FunSuite

/** Normalizing reads a program into the shared tree and writes it again in its own language, laid out as formatting
  * lays it out, and lists what that changes: the relevant patterns, then every changed passage.
  */
class NormalizationSpec extends FunSuite {
  test("a program normalizing changes is written again, each change named; one it leaves as it is has no normalization") {
    val source = "class math:\n\n    def gotcha():\n        print(\"ha, gotcha\")\n\n\nmath.gotcha()\n"
    val normalized = ProgrammingStateConverter.normalization(ProgrammingStateTextBased.fromRaw(source, Python)).get
    val written = normalized.state.moduleTexts.head
    assert(written.contains("    @staticmethod\n    def gotcha():"), written)
    // A module of classes alone runs nothing: no empty `def main()` is added to it.
    val classes = ProgrammingStateTextBased.fromRaw("class Box:\n    def size(self):\n        return 1\n", Python)
    assert(ProgrammingStateConverter.normalization(classes).forall(!_.state.moduleTexts.head.contains("def main")))
    // The pattern reading applied, at the method.
    val pattern = normalized.changes.find(_.kind == PipelineDiagnosticKind.AppliedPattern(layer.PatternId("python-method-without-self-is-static"), true))
    assertEquals(pattern.flatMap(_.location).map(_.span.startLine), Some(3), normalized.changes)
    val passages = normalized.changes.filter(_.step == Normalization.textStep)
    assert(passages.nonEmpty && passages.forall(_.location.nonEmpty), normalized.changes)
    // Every other change is named line by line where it stands in the text read; the class line, which a pattern
    // reports, is not named again.
    assertEquals(passages.map(change => change.location.get.span.startLine -> change.message.getInLanguage(English)), Vector(
      2 -> "Blank lines left out: 1", 3 -> "Added: @staticmethod", 6 -> "Blank lines left out: 1",
      7 -> "Changed: math.gotcha() → Math.gotcha()", 7 -> "Added: def main():; main()"))
    // Normalizing what it wrote changes nothing more.
    assertEquals(ProgrammingStateConverter.normalization(normalized.state), None)
  }

  test("normalization is part of the conversion analysis only where it is asked for") {
    val state = ProgrammingStateTextBased.fromRaw("x = 3\nprint(x + 1)\n", Python)
    assertEquals(ProgrammingStateConverter.conversionAnalysis(state, Nil).normalization, None)
    assertEquals(ProgrammingStateConverter.conversionAnalysis(state, Nil, normalize = true).normalization, ProgrammingStateConverter.normalization(state))
  }
}
