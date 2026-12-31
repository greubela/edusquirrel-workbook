package it.evadid.workbook.interactions.programming.feedbackdemo

import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage}
import it.evadid.core.datastructures.language.{LanguageMap, LanguageTexts, MapTexts}
import it.evadid.core.datastructures.state.State
import it.evadid.vm.execution.unittest.{AssertionComparison, ComparisonOperator}
import it.evadid.workbook.interactions.programming.feedbackdemo.BlockFeedbackTestResultFormatter.ExpectedActual
import it.evadid.workbook.interactions.programming.feedbackdemo.model.{PythonTestResult, TestEnding}
import it.evadid.workbook.support.TestLanguageMaps
import munit.FunSuite

/** A failed test shows what it expected and what the run gave, from its typed ending, with the texts of the demo's
  * language map.
  */
class BlockFeedbackTestResultFormatterSpec extends FunSuite {
  private val texts: LanguageTexts = TestLanguageMaps.texts(State(German))(id =>
    Some(LanguageMap.tabulate[HumanLanguage](Seq(German, English).map(found => found -> MapTexts.text(found)(id)).toMap))).now()
    .getOrElse(throw AssertionError("The texts follow the language at once."))

  private def text(key: String, values: String*) = texts.text(FeedbackDemoExercises.text(key), values)

  private def shown(ending: TestEnding) = BlockFeedbackTestResultFormatter.expectedActual(PythonTestResult("case", ending, ""), texts)

  private def compared(operator: ComparisonOperator, expectedLeft: Boolean = false) =
    TestEnding.Mismatch(AssertionComparison(operator, "9", "1", expectedLeft))

  test("a failed comparison shows the compared values, with the relation where it is not equality") {
    assertEquals(shown(compared(ComparisonOperator.Eq)), Some(ExpectedActual(text("testExpected"), "9", text("testActual"), "1")))
    assertEquals(shown(compared(ComparisonOperator.Lt, expectedLeft = true)).map(_.expected), Some("> 9"))
    assertEquals(shown(compared(ComparisonOperator.In, expectedLeft = true)).map(_.expected), Some(text("testContains", "9")))
    assertEquals(shown(compared(ComparisonOperator.NotIn)).map(_.expected), Some("not in 9"))
  }

  test("a crash shows the traceback's last line as the error, a pass or an unexplained failure nothing") {
    val crash = TestEnding.Crashed("Traceback (most recent call last):\n  File \"main.py\", line 3, in f\nZeroDivisionError: division by zero")
    assertEquals(shown(crash),
      Some(ExpectedActual(text("testExpected"), text("testRunsWithoutError"), text("testError"), "ZeroDivisionError: division by zero")))
    assertEquals(shown(TestEnding.Passed), None)
    assertEquals(shown(TestEnding.Failed), None)
  }

  test("a test's description fills its assert line and its hint into the language map's texts") {
    val test = DemoTutorScaffolder.unitTests(FeedbackDemoExercises.maxInList.graders.availableGraders).head
    val plain = DemoTutorScaffolder.describe(test, None, texts)
    assertEquals(plain, text("testChecksEqual", "max_in_list([1, 2, 3])", "3"))
    assertEquals(DemoTutorScaffolder.describe(test, Some("tip"), texts), text("testWithHint", plain, "tip"))
    assert(plain.contains("max_in_list([1, 2, 3])") && !plain.contains("feedbackDemo/"), plain)
  }
}
