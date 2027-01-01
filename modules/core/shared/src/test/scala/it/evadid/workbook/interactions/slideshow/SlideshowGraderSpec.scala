package it.evadid.workbook.interactions.slideshow

import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.abstractions.grading.{GradingEvidence, Verdict}
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.history.InteractionState
import it.evadid.workbook.support.{OfflineController, TestExecutionContext}
import it.evadid.workbook.sync.UpdateImportance.MAJOR
import java.time.Instant
import it.evadid.workbook.reports.InteractionReport
import munit.FunSuite

import scala.concurrent.{ExecutionContext, Future}

class SlideshowGraderSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private def slide(index: Int) = ContentDisplay(ElementId(s"slide-$index"), WorkbookContent(LanguageMapContentId(s"test/slide$index")))

  private val deck = Slideshow(ElementId("deck"), (0 to 2).map(slide))

  private def showing(index: Int): SlideshowState = deck.showing(index).get

  test("a slideshow is complete once its history showed every slide, whichever slide it shows now; the furthest slide is read from it too") {
    val answers = OfflineController.of(deck)
    val unanswered = deck.furthestShown(answers.currentHistory(deck))
    val grader = deck.gradingElements.head

    def show(index: Int): Future[Verdict] = {
      answers.setStateFromUserInteraction(deck, showing(index), MAJOR)
      answers.feedback(deck).getOrCalculateGrading().map(_.graderResultMap(grader).verdict.get)
    }

    for {
      first <- show(1)
      second <- show(2)
      // The first slide was recorded as graded before; that result held for the history it read.
      again <- show(1)
      all <- show(0)
      atStart = InteractionReport.of(deck, answers.currentHistory(deck))
      back <- show(1)
    } yield {
      assertEquals(Seq(first, second, again, all, back), Seq(Verdict.PartiallyCorrect, Verdict.PartiallyCorrect,
        Verdict.PartiallyCorrect, Verdict.Correct, Verdict.Correct))
      assert(atStart.finished && atStart.progress.correct, "back on its first slide, the start, it stays complete")
      val history = answers.currentHistory(deck)
      assertEquals((unanswered, deck.furthestShown(history)), (None, Some(2)), "the furthest slide, not the one shown now")
      assertEquals(history.gradingForState(deck.gradingElements, showing(1)).graderResultMap(grader).verdict, Some(Verdict.Correct))
      val serializer = deck.interactionFormat.historySerializer
      assertEquals(serializer.deserialize(serializer.serialize(history)), history)
    }
  }

  test("graded without its history, only the shown slide counts; with it, every answer it recorded") {
    val grader = deck.gradingElements.head
    val history = GradingEvidence((0 to 1).map(index => InteractionState(showing(index), MAJOR, Instant.EPOCH)))
    for {
      alone <- grader.resultFor(showing(2), TestExecutionContext())
      single <- Slideshow(ElementId("single"), Seq(slide(0))).gradingElements.head.resultFor(Slideshow(ElementId("single"), Seq(slide(0))).defaultValue, TestExecutionContext())
      withHistory <- grader.resultFor(showing(2), TestExecutionContext(), history)
    } yield assertEquals(Seq(alone, single, withHistory).flatMap(_.verdict),
      Seq(Verdict.PartiallyCorrect, Verdict.Correct, Verdict.Correct))
  }

  test("a restored slideshow cannot show a foreign slide") {
    intercept[IllegalArgumentException](deck.validateState(SlideshowState(slide(8).asRef)))
  }
}
