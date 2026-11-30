package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{EvaLanguage, Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.code.controlStructures.BeForEach
import it.evadid.vm.code.errors.BeExpressionUnsupported
import it.evadid.workbook.interactions.programming.state.*
import munit.FunSuite

/** Loops over a list's items ([[BeForEach]]) in every language. */
class ForEachConversionSpec extends FunSuite {
  private def via(state: ProgrammingState, language: ProgrammingLanguage): ProgrammingState = {
    val result = state.toBeExpression.convertToLanguage(language)
    result.finalState.getOrElse(fail(s"No $language state: $result"))
  }
  private def loops(state: ProgrammingState) = state.toBeExpression.expression.subtree.collect { case loop: BeForEach => loop }.toList

  private val java = ProgrammingState.fromRaw(
    """import java.util.ArrayList;
      |import java.util.List;
      |
      |public class Main {
      |  public static void main(String[] args) {
      |    List<Integer> lengths = new ArrayList<>(List.of(3, 4, 5));
      |    int total = 0;
      |    for (int length : lengths) {
      |      total = total + length;
      |    }
      |    System.out.println(total);
      |  }
      |}""".stripMargin, Java)

  test("Java's enhanced for, Python's for-in and Snap's for each are one loop over the items") {
    assertEquals(loops(java).map(_.variable.name.spelling()), List("length"))
    val python = via(java, Python).toString
    assert(python.contains("for length in lengths:"), python)
    val printed = via(java, Java).toString
    assert(printed.contains("for (int length : lengths) {"), printed)
    for language <- Seq(Python, SnapLanguage, EvaLanguage) do
      assertEquals(via(via(java, language), Java).toString, printed, s"via $language")
  }

  test("the loop runs once per item, in order") {
    val execution = java.toBeExpression.programExecution
    assert(execution.completed, execution.status.toString)
    assertEquals(execution.stdout, "12\n")
    val python = ProgrammingState.fromRaw("words = [\"a\", \"b\"]\nfor word in words:\n    print(word)\n", Python)
    assertEquals(python.toBeExpression.programExecution.stdout, "a\nb\n")
  }

  test("a loop over anything but a list is unsupported") {
    val state = ProgrammingState.fromRaw("for letter in \"abc\":\n    print(letter)\n", Python)
    assert(state.toBeExpression.expression.subtree.exists(_.isInstanceOf[BeExpressionUnsupported]))
  }
}
