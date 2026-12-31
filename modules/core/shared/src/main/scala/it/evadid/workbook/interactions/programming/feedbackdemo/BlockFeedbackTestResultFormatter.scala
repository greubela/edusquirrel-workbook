package it.evadid.workbook.interactions.programming.feedbackdemo

import it.evadid.core.datastructures.language.LanguageTexts
import it.evadid.vm.execution.unittest.{AssertionComparison, ComparisonOperator}
import it.evadid.workbook.interactions.programming.feedbackdemo.model.{PythonTestResult, TestEnding}

/** How the demo shows a failed test: what it expected and what the run gave instead, in the texts' language. */
object BlockFeedbackTestResultFormatter {

  final case class ExpectedActual(
      expectedLabel: String,
      expected: String,
      actualLabel: String,
      actual: String
  )

  /** What `test` expected and what its run gave instead: the values of a failed comparison, or the error the program
    * stopped with; nothing for a passed test or a failure that published neither.
    */
  def expectedActual(test: PythonTestResult, texts: LanguageTexts): Option[ExpectedActual] = test.ending match {
    case TestEnding.Mismatch(comparison) =>
      Some(ExpectedActual(text(texts, "testExpected"), expected(comparison, texts), text(texts, "testActual"), comparison.actual))
    case TestEnding.Crashed(error) =>
      Some(ExpectedActual(text(texts, "testExpected"), text(texts, "testRunsWithoutError"), text(texts, "testError"),
        condensedError(error)))
    case TestEnding.Passed | TestEnding.Failed => None
  }

  private def text(texts: LanguageTexts, key: String, values: String*): String =
    texts.text(FeedbackDemoExercises.text(key), values)

  /** What a failed comparison expected of the actual value: the value itself for `==`, else the relation the actual
    * value should have to it.
    */
  private def expected(comparison: AssertionComparison, texts: LanguageTexts): String = {
    val left = comparison.expectedLeft
    val value = comparison.expected
    def operator(symbol: String) = s"$symbol $value"
    comparison.operator match {
      case ComparisonOperator.Eq => value
      case ComparisonOperator.NotEq => operator("!=")
      case ComparisonOperator.Lt => operator(if left then ">" else "<")
      case ComparisonOperator.LtE => operator(if left then ">=" else "<=")
      case ComparisonOperator.Gt => operator(if left then "<" else ">")
      case ComparisonOperator.GtE => operator(if left then "<=" else ">=")
      case ComparisonOperator.Is => operator("is")
      case ComparisonOperator.IsNot => operator("is not")
      case ComparisonOperator.In => if left then text(texts, "testContains", value) else operator("in")
      case ComparisonOperator.NotIn => if left then text(texts, "testNotContains", value) else operator("not in")
    }
  }

  /** A Python traceback's final exception line; other text as it is. */
  private def condensedError(error: String): String = {
    val lines = error.replace("\r\n", "\n").split("\n").map(_.trim).filter(_.nonEmpty)
    lines.reverseIterator.find(line => !Seq("File \"", "Traceback", "During handling", "The above exception").exists(line.startsWith))
      .orElse(lines.lastOption).getOrElse(error)
  }
}
