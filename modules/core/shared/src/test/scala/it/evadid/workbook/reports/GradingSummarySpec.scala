package it.evadid.workbook.reports

import it.evadid.core.datastructures.language.AppLanguage.Python
import munit.FunSuite
import it.evadid.workbook.abstractions.grading.*
import GradingFixtures.*
import GradingSummary.Status
import it.evadid.workbook.abstractions.feedback.FeedbackState
import it.evadid.workbook.interactions.programming.AdditionalProgrammingTestInfo
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.vm.state.ProgrammingState

class GradingSummarySpec extends FunSuite {
  private val state: ProgrammingState = ProgrammingState.fromRaw("forward(1)", Python)
  private val graders = Seq("first", "second").map(id => ProgrammingUnitTestGrader(id, "assert True", GradingImportance.REQUIRED_TEST))

  private type Known = FeedbackState[Assessment[AdditionalProgrammingTestInfo]]

  private def graded(statuses: Seq[Known]): GradedState[ProgrammingState, AdditionalProgrammingTestInfo] =
    GradedState(state, graders.zip(statuses).map((grader, status) => grader -> GradingResult(grader, state, status)).toMap)

  private val Correct: Known = assessed(Verdict.Correct)
  private val Incorrect: Known = assessed(Verdict.Incorrect)
  private val PartiallyCorrect: Known = assessed(Verdict.PartiallyCorrect)
  private val Pending: Known = pending()

  test("one aggregate status governs pending, errors, correctness and mixed outcomes") {
    val error = failed("private diagnostic")
    Seq(
      (Seq(Correct, Correct), Status.Assessed(Verdict.Correct)),
      (Seq(Correct, Incorrect), Status.Assessed(Verdict.PartiallyCorrect)),
      (Seq(Incorrect, Incorrect), Status.Assessed(Verdict.Incorrect)),
      (Seq(PartiallyCorrect, Incorrect), Status.Assessed(Verdict.Incorrect)),
      (Seq(Pending, Correct), Status.Pending),
      (Seq(NotRequested, Pending), Status.NotRequested)
    ).foreach { (statuses, expected) =>
      val value = graded(statuses)
      val summary = GradingSummary(graders, value)
      assertEquals(summary.status, expected)
      assertEquals(value.totalEvaluation(), expected)
    }
    val summary = GradingSummary(graders, graded(Seq(error, Correct)))
    assertEquals(summary.status, Status.Error)
    assertEquals(summary.errors, 1)
    assertEquals(summary.retries, 1)
    assert(!summary.status.toString.contains("private diagnostic"))
  }

  test("missing authored results prevent an all-correct status and empty grading is unrequested") {
    val summary = GradingSummary(graders, graded(Seq(Correct)))
    assertEquals(summary.status, Status.NotRequested)
    assertEquals(summary.correct, 1)
    assertEquals(summary.total, 2)
    assertEquals(summary.unavailable, 1)
    assertEquals(GradingSummary(Seq.empty, GradedState[ProgrammingState, AdditionalProgrammingTestInfo](state)).status, Status.NotRequested)
  }

  test("stale and removed graders are excluded and duplicated authored keys count once") {
    val removed = ProgrammingUnitTestGrader("removed", "assert True", GradingImportance.REQUIRED_TEST)
    val stale = GradingResult(graders.last, ProgrammingState.fromRaw("old", Python), Correct)
    val value = graded(Seq(Correct)).copy(graderResultMap = graded(Seq(Correct)).graderResultMap ++
      Map(graders.last -> stale, removed -> GradingResult(removed, state, Correct)))
    val summary = GradingSummary(graders ++ graders, value)
    assertEquals(summary.correct, 1)
    assertEquals(summary.total, 2)
    assertEquals(summary.notRequested, 1)
    assertEquals(summary.status, Status.NotRequested)
  }
}
