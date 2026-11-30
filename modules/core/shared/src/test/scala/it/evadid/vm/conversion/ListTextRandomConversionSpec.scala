package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{EvaLanguage, Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.code.errors.BeExpressionUnsupported
import it.evadid.workbook.interactions.programming.state.*
import munit.FunSuite

/** A list's contains, index of, remove and insert, splitting a text and random whole numbers in every language. */
class ListTextRandomConversionSpec extends FunSuite {
  private def via(state: ProgrammingState, language: ProgrammingLanguage): ProgrammingState = {
    val result = state.toBeExpression.convertToLanguage(language)
    result.finalState.getOrElse(fail(s"No $language state: $result"))
  }
  private def unsupported(state: ProgrammingState) =
    state.toBeExpression.expression.subtree.collect { case part: BeExpressionUnsupported => part.originalSource }.toList

  private def java(body: String) = ProgrammingState.fromRaw(
    s"import java.util.ArrayList;\nimport java.util.List;\n\npublic class Main {\n  public static void main(String[] args) {\n$body\n  }\n}", Java)

  private val lists = java(
    """    List<Integer> values = new ArrayList<>(List.of(3, 1, 4));
      |    values.add(1, 9);
      |    values.remove(0);
      |    System.out.println(values.contains(4));
      |    System.out.println(values.indexOf(1));
      |    System.out.println(values.indexOf(7));
      |    List<String> words = WorkbookText.split("a,b,,c", ",");
      |    System.out.println(words.size());
      |    System.out.println(values.size());""".stripMargin)

  test("list operations and the shared split are spelled in each language") {
    assertEquals(unsupported(lists), List.empty[String])
    val python = via(lists, Python).toString
    for spelled <- Seq("values.insert(1, 9)", "values.pop(0)", "4 in values", "index_of(values, 1)", "def index_of(items, value):",
        "\"a,b,,c\".split(\",\")") do
      assert(python.contains(spelled), s"$spelled in\n$python")
    val printed = via(lists, Java).toString
    for spelled <- Seq("values.add(1, 9)", "values.remove(0)", "values.contains(4)", "values.indexOf(1)",
        "WorkbookText.split(\"a,b,,c\", \",\")") do
      assert(printed.contains(spelled), s"$spelled in\n$printed")
    for language <- Seq(Python, SnapLanguage, EvaLanguage) do
      assertEquals(via(via(lists, language), Java).toString, printed, s"via $language")
  }

  test("the program runs the list operations and keeps empty pieces of a split") {
    val execution = lists.toBeExpression.programExecution
    assert(execution.completed, execution.status.toString)
    val lines = execution.stdout.linesIterator.toList
    assertEquals(lines.drop(1), List("1", "-1", "4", "3"))
  }

  test("random whole numbers include both bounds: randint, WorkbookRandom.between and Snap's pick random") {
    val python = ProgrammingState.fromRaw("import random\ndice = random.randint(1, 6)\nprint(dice)\n", Python)
    assertEquals(unsupported(python), List.empty[String])
    val asJava = via(python, Java).toString
    assert(asJava.contains("WorkbookRandom.between(1, 6)"), asJava)
    val asPython = via(python, Python).toString
    assert(asPython.contains("randint(1, 6)") && asPython.contains("from random import randint"), asPython)
    for language <- Seq(Java, SnapLanguage, EvaLanguage) do
      assertEquals(via(via(python, language), Python).toString, asPython, s"via $language")
  }

  test("Java's remove of a value, which lists do not share, stays unsupported") {
    val state = java("    List<String> names = new ArrayList<>(List.of(\"a\"));\n    names.remove(\"a\");")
    assertEquals(unsupported(state).size, 1)
  }
}
