package it.evadid.vm.conversion

import it.evadid.vm.state.ProgramFixtures

import it.evadid.vm.diagnostics.DiagnosticKind
import it.evadid.core.datastructures.language.AppLanguage.{English, German, Java, Python}
import it.evadid.vm.state.ProgrammingStateTextBased
import munit.FunSuite
import it.evadid.core.datastructures.language.MapTexts.getInLanguage

/** Normalizing reads a program into the shared tree and writes it again in its own language, laid out as formatting
  * lays it out, and lists what that changes: the relevant patterns, then every changed passage.
  */
class NormalizationSpec extends FunSuite {
  test("a program normalizing changes is written again, each change named; one it leaves as it is has no normalization") {
    val source = "class maths:\n\n    def gotcha():\n        print(\"ha, gotcha\")\n\n\nmaths.gotcha()\n"
    val normalized = ProgrammingStateConverter.normalization(ProgrammingStateTextBased.fromRaw(source, Python)).get
    val written = normalized.state.moduleTexts.head
    assert(written.contains("    @staticmethod\n    def gotcha():"), written)
    // A module of classes alone runs nothing: no empty `def main()` is added to it.
    val classes = ProgrammingStateTextBased.fromRaw("class Box:\n    def size(self):\n        return 1\n", Python)
    assert(ProgrammingStateConverter.normalization(classes).forall(!_.state.moduleTexts.head.contains("def main")))
    // The pattern reading applied, at the method.
    val pattern = normalized.changes.find(_.kind == DiagnosticKind.AppliedPattern(layer.PatternId("python-method-without-self-is-static"), true))
    assertEquals(pattern.flatMap(_.location).map(_.span.startLine), Some(3), normalized.changes)
    val passages = normalized.changes.filter(_.step == Normalization.textStep)
    assert(passages.nonEmpty && passages.forall(_.location.nonEmpty), normalized.changes)
    // Every other change is named line by line where it stands in the text read; the class line, which a pattern
    // reports, is not named again.
    assertEquals(passages.map(change => change.location.get.span.startLine -> change.message.getInLanguage(English)), Vector(
      2 -> "Blank lines left out: 1", 3 -> "Added: @staticmethod", 6 -> "Blank lines left out: 1",
      7 -> "Changed (maths becomes Maths): maths.gotcha() → Maths.gotcha()", 7 -> "Added: def main():; main()"))
    // Lines written in place of a line left out are named at that line, not at the line after it.
    val augmented = ProgramFixtures.python("import turtle\n\ndef main():\n    turtle.forward(100)\n    i+=1\n\nmain()\n")
    val replaced = ProgrammingStateConverter.normalization(augmented).get.changes.filter(_.step == Normalization.textStep)
    assertEquals(replaced.map(change => change.location.get.span.startLine -> change.message.getInLanguage(English)),
      Vector(2 -> "Added: from typing import Any", 5 -> "Left out: i+=1", 5 -> "Added: i: Any = i + 1", 6 -> "Blank lines left out: 1"))
    // A while loop counting by more than one stays one, so nothing says that it becomes a `for`.
    val counting = ProgramFixtures.python("import turtle\nn = 5\nwhile n < 20:\n    turtle.forward(n)\n    n = n + 2\n")
    assert(ProgrammingStateConverter.normalization(counting).get.changes.forall(_.kind != DiagnosticKind.AppliedPattern(layer.PatternId("neutral-while-to-counting-for"), true)))
    // Normalizing what it wrote changes nothing more.
    assertEquals(ProgrammingStateConverter.normalization(normalized.state), None)
  }

  test("a Java program's own functions keep `public static`, and a changed line names the words it changes") {
    def text(square: String) = "public class Main {\n    " + square + " void square(int n) {\n        Turtle.forward(n);\n    }\n\n" +
      "    public static void main(String[] unusableArgs) {\n        square(10);\n    }\n}"

    val kept = ProgramFixtures.java(text("public static"))
    assertEquals(ProgrammingStateConverter.normalization(kept).map(_.changes), None)
    val helper = ProgramFixtures.java(text("static"))
    val passages = ProgrammingStateConverter.normalization(helper).get.changes.filter(_.step == Normalization.textStep)
    assertEquals(passages.map(change => change.location.get.span.startLine -> change.message.getInLanguage(German)), Vector(
      2 -> "Geändert (public ergänzt): static void square(int n) { → public static void square(int n) {"))
  }

  test("a class the program lacks keeps its name in a call, which Python writes as a function's") {
    val state = ProgrammingStateTextBased.fromRaw("import shapes\ncircle=Circle(3)\nother=shapes.Circle(3)", Python)
    val normalized = ProgrammingStateConverter.normalization(state).get.state.toString
    assert(normalized.contains("circle = Circle(3)") && normalized.contains("other = shapes.Circle(3)"), normalized)
  }

  test("normalization is part of the conversion analysis only where it is asked for") {
    val state = ProgrammingStateTextBased.fromRaw("x = 3\nprint(x + 1)\n", Python)
    assertEquals(ProgrammingStateConverter.conversionAnalysis(state, Nil).normalization, None)
    assertEquals(ProgrammingStateConverter.conversionAnalysis(state, Nil, normalize = true).normalization, ProgrammingStateConverter.normalization(state))
  }
}
