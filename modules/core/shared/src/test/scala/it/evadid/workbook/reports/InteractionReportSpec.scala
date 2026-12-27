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
    assertEquals(submitted.report.grading.status, GradingSummary.Status.Assessed(Verdict.Correct))
  }

  test("only a default answer reports as not interacted; an unreadable history as the default with its failure") {
    val onlyDefault = InteractionHistory.empty(AssignmentInteractionFormat)
      .addState(InteractionState(matching.defaultValue, UpdateImportance.DEFAULT, at(1)))
    val report = InteractionReport.of(matching, onlyDefault)
    assertEquals(report.answer, matching.defaultValue)
    assert(!report.interacted && !report.finished)
    assertEquals(report.progress, InteractionProgress.NotInteracted)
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
  }
}
