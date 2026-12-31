package it.evadid.workbook.interactions.programming.feedbackdemo

import it.evadid.core.datastructures.language.LanguageTexts
import it.evadid.workbook.abstractions.WorkbookLabel
import it.evadid.workbook.interactions.programming.feedbackdemo.FeedbackDemoExercises.textIn
import it.evadid.workbook.interactions.programming.feedbackdemo.model.{ExpectedRelation, PythonTestResult, TestEnding}

/** How the demo shows a failed test: what it expected and what the run gave instead, in the texts' language. */
object BlockFeedbackTestResultFormatter {

  final case class ExpectedActual(
      expectedLabel: String,
      expected: String,
      actualLabel: String,
      actual: String
  )

  /** What `test` expected and what its run gave instead: the values of a failed comparison, with their relation
    * ([[ExpectedRelation]]), or the error the program stopped with ([[RuntimeErrors.headline]]); nothing for a passed
    * test or a failure that published neither.
    */
  def expectedActual(test: PythonTestResult, texts: LanguageTexts): Option[ExpectedActual] = test.ending match {
    case TestEnding.Mismatch(comparison) =>
      val value = comparison.expected
      val expected = ExpectedRelation.of(comparison) match {
        case ExpectedRelation.Equal => value
        case ExpectedRelation.Operator(symbol) => s"$symbol $value"
        case ExpectedRelation.Contains(negated) => textIn(texts, if negated then "testNotContains" else "testContains", value)
      }
      Some(ExpectedActual(textIn(texts, "testExpected"), expected, textIn(texts, "testActual"), comparison.actual))
    case TestEnding.Crashed(error) =>
      Some(ExpectedActual(textIn(texts, "testExpected"), textIn(texts, "testRunsWithoutError"),
        texts.text(WorkbookLabel.InteractionRow("Error")), RuntimeErrors.headline(error)))
    case TestEnding.Passed | TestEnding.Failed => None
  }
}
