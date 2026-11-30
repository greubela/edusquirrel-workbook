package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{EvaLanguage, Java, Python, SnapLanguage}
import it.evadid.vm.code.errors.BeExpressionUnsupported
import it.evadid.workbook.interactions.programming.state.*
import munit.FunSuite

/** Text methods ([[it.evadid.vm.modules.TextFunctionality]]) and the shared maths built-ins in every language. */
class TextAndMathConversionSpec extends FunSuite {
  private def via(state: ProgrammingState, language: it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage): ProgrammingState = {
    val result = state.toBeExpression.convertToLanguage(language)
    result.finalState.getOrElse(fail(s"No $language state: $result"))
  }
  private def unsupported(state: ProgrammingState) =
    state.toBeExpression.expression.subtree.collect { case part: BeExpressionUnsupported => part.originalSource }.toList

  private val java = ProgrammingState.fromRaw(
    """public class Main {
      |  public static void main(String[] args) {
      |    String word = "  Hello  ";
      |    String clean = word.trim();
      |    System.out.println(clean.length());
      |    System.out.println(clean.toUpperCase() + clean.toLowerCase());
      |    System.out.println(String.valueOf(clean.charAt(1)));
      |    System.out.println(clean.contains("ell"));
      |    System.out.println(1 < 2);
      |    System.out.println(Math.round(2.5) + Math.abs(2 - 5) + Math.max(1, 2) + Math.min(4, 5));
      |    System.out.println(Math.PI);
      |  }
      |}""".stripMargin, Java)

  test("Java's text methods and maths are shared built-ins, written in each language's own spelling") {
    assertEquals(unsupported(java), List.empty[String])
    val python = via(java, Python).toString
    for spelled <- Seq("word.strip()", "len(clean)", "clean.upper()", "clean.lower()", "clean[1]", "\"ell\" in clean",
        "math.floor(2.5 + 0.5)", "abs(2 - 5)", "max(1, 2)", "min(4, 5)", "math.pi", "import math") do
      assert(python.contains(spelled), s"$spelled in\n$python")
    val printed = via(java, Java).toString
    for spelled <- Seq("word.trim()", "clean.length()", "clean.toUpperCase()", "String.valueOf(clean.charAt(1))",
        "clean.contains(\"ell\")", "Math.round(2.5)", "Math.PI") do
      assert(printed.contains(spelled), s"$spelled in\n$printed")
  }

  test("text and maths survive the routes through every language, Snap's own blocks included") {
    val direct = via(java, Java).toString
    for language <- Seq(Python, SnapLanguage, EvaLanguage) do
      assertEquals(via(via(java, language), Java).toString, direct, s"via $language")
    val snap = via(java, SnapLanguage).toString
    // Snap's primitives where it has them; trim and contains are blocks the project defines, and calls.
    for expected <- Seq("reportTextAttribute", "reportLetter", "reportRound", "reportVariadicMax", "Attribute(s,trim %txt",
        "Attribute(s,%txt contains %txt", "Attribute(s,pi") do
      assert(snap.contains(expected), expected)
    for definition <- Seq("trim %", "contains %", "pi,") do
      assert("block-definition,Vector\\(Attribute\\(s,[^,]*".r.findAllIn(snap).exists(_.contains(definition.stripSuffix(","))), definition)
  }

  test("Python's text operations read as the same built-ins") {
    val python = ProgrammingState.fromRaw("word = \"Snap\"\nprint(len(word))\nprint(word[0])\nprint(\"na\" in word)\nprint(word.lower().strip())\n", Python)
    assertEquals(unsupported(python), List.empty[String])
    val asJava = via(python, Java).toString
    for spelled <- Seq("word.length()", "String.valueOf(word.charAt(0))", "word.contains(\"na\")", "word.toLowerCase().trim()") do
      assert(asJava.contains(spelled), s"$spelled in\n$asJava")
    assertEquals(via(via(python, Java), Python).toString, via(python, Python).toString)
  }

  test("the program runs its text and maths") {
    val execution = java.toBeExpression.programExecution
    assert(execution.completed, execution.status.toString)
    val lines = execution.stdout.linesIterator.toList
    // A truth value prints as comparisons do.
    assertEquals(lines.patch(3, Nil, 2), List("5", "HELLOhello", "e", "12", math.Pi.toString))
    assertEquals(lines(3), lines(4))
  }

  test("a method call on a value of no known class keeps its source as an unsupported part") {
    val state = ProgrammingState.fromRaw("count = 3\nprint((count + 1).foo(2))\n", Python)
    assertEquals(unsupported(state), List("(count + 1).foo(2)"))
  }
}
