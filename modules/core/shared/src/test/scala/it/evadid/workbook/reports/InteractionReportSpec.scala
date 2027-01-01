package it.evadid.workbook.reports

import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.abstractions.InteractionFormat.AssignmentInteractionFormat
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.history.{InteractionHistory, InteractionState}
import it.evadid.workbook.interactions.assignment.{AssignmentGrader, AssignmentInteraction, AssignmentState}
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.sync.model.InteractionHistoryJson
import munit.FunSuite

import java.time.{LocalDateTime, ZoneOffset}
import scala.util.Failure

class InteractionReportSpec extends FunSuite {
  private def id(s: String) = LanguageMapContentId(s"test/$s")

  private val matching = AssignmentInteraction.matching(ElementId("report-matching"), None, Seq(id("a"), id("b")).map(WorkbookContent.IdBasedContent.apply),
    Seq(id("x"), id("y")).map(WorkbookContent.IdBasedContent.apply), Some(Seq(0, 1)))
  private val grader = matching.gradingElements.head.asInstanceOf[AssignmentGrader]
  private val correct = AssignmentState(Seq(Some(0), Some(1)))

  private def at(minute: Int) = LocalDateTime.of(2026, 1, 1, 10, minute).toInstant(ZoneOffset.UTC)

  private val answered = InteractionHistory.empty(AssignmentInteractionFormat)
    .addState(InteractionState(correct, UpdateImportance.MAJOR, at(1)))
    .addGrading(GradingResult(grader, correct, GradingFixtures.assessed(Verdict.Correct, at(2), data = Some(0))))

  test("a default answer recorded after a given one does not replace it: page, review and summary report the given one") {
    // A device that opened the exercise fresh records its default at its own time, later than the answers it loads.
    val withLaterDefault = answered.addState(InteractionState(matching.defaultValue, UpdateImportance.DEFAULT, at(3)))
    assertEquals(withLaterDefault.latestAnswer.map(_.value), Some(correct))
    val report = InteractionReport.of(matching, withLaterDefault)
    assertEquals(report.answer, correct)
    assert(report.interacted)
    assert(report.finished)
    assertEquals(report.progress, InteractionProgress.Correct)
    val submitted = SubmittedInteraction(matching, Some(InteractionHistoryJson.fromHistory(AssignmentInteractionFormat, withLaterDefault)))
    assertEquals(submitted.report.answer, correct)
    assertEquals(submitted.report.grading.status, GradingSummary.Status.Assessed(GradingSummary.Level.Correct))
  }

  test("only a default answer reports as not interacted; an unreadable history as the default with its failure") {
    val onlyDefault = InteractionHistory.empty(AssignmentInteractionFormat)
      .addState(InteractionState(matching.defaultValue, UpdateImportance.DEFAULT, at(1)))
    val report = InteractionReport.of(matching, onlyDefault)
    assertEquals(report.answer, matching.defaultValue)
    assert(!report.interacted && !report.finished)
    assertEquals(report.progress, InteractionProgress.NotInteracted)
    // Given, judged and taken back: the page shows it as untouched, its history stays.
    val takenBack = InteractionReport.of(matching, answered.addState(InteractionState(matching.defaultValue, UpdateImportance.MAJOR, at(3))))
    assert(!takenBack.interacted && !takenBack.finished)
    assertEquals((takenBack.progress, takenBack.gradingAction), (InteractionProgress.NotInteracted, GradingAction.Unavailable))
    val failure = IllegalStateException("unreadable")
    val unreadable = InteractionReport.of(matching, Failure(failure))
    assertEquals(unreadable.unreadable, Some(failure))
    assertEquals(unreadable.answer, matching.defaultValue)
    assert(!unreadable.interacted)
  }

  test("a task is correct only when all its interactions are, and interacted once any is answered") {
    import InteractionProgress.*
    assertEquals(ofTask(Seq.empty), NotInteracted)
    assertEquals(ofTask(Seq(NotInteracted, NotInteracted)), NotInteracted)
    assertEquals(ofTask(Seq(Correct, NotInteracted, NotInteracted)), Interacted)
    assertEquals(ofTask(Seq(Correct, Interacted, CorrectByAi)), Interacted)
    assertEquals(ofTask(Seq(Correct, CorrectByAi)), CorrectByAi)
    assertEquals(ofTask(Seq(Correct, Correct)), Correct)
    assertEquals(ofTask(Seq(Correct, Incorrect)), Incorrect)
    assertEquals(ofTask(Seq(RequiredCorrect, PartiallyCorrect)), PartiallyCorrect)
    assertEquals(ofTask(Seq(Correct, RequiredCorrect)), RequiredCorrect)
    assertEquals(ofTask(Seq(Incorrect, NotInteracted)), Interacted)
  }

  test("progress orders the tests' levels between interacted and correct; solved from required-correct on") {
    import InteractionProgress.*
    assertEquals(values.toSeq, Seq(NotInteracted, Interacted, Incorrect, PartiallyCorrect, RequiredCorrect, CorrectByAi, Correct))
    assertEquals(values.toSeq.filter(_.correct), Seq(RequiredCorrect, CorrectByAi, Correct))
  }

  test("checking offers nothing for the default answer, a check until every test judged it, then when that was") {
    val wrong = AssignmentState(Seq(Some(1), Some(0)))
    val wrongGiven = InteractionHistory.empty(AssignmentInteractionFormat).addState(InteractionState(wrong, UpdateImportance.MAJOR, at(1)))
    assertEquals(InteractionReport.of(matching, InteractionHistory.empty(AssignmentInteractionFormat)).gradingAction, GradingAction.Unavailable)
    assertEquals(InteractionReport.of(matching, wrongGiven).gradingAction, GradingAction.Check)
    val judged = InteractionReport.of(matching, wrongGiven.addGrading(GradingResult(grader, wrong, GradingFixtures.assessed(Verdict.Incorrect, at(2), data = Some(0)))))
    assertEquals(judged.gradingAction, GradingAction.Checked(at(2)))
    assertEquals(judged.progress, InteractionProgress.Incorrect)
    assertEquals(InteractionReport.of(matching, answered).gradingAction, GradingAction.Checked(at(2)))
  }
}
