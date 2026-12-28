package it.evadid.workbook.history

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.sync.Application
import it.evadid.workbook.session.user.UserId
import it.evadid.core.datastructures.state.State
import it.evadid.core.util.logging.BasicLogger
import it.evadid.core.util.logging.derived.SyncLogger
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.InteractionFormat.TextInteractionFormat
import it.evadid.workbook.abstractions.annotation.AnnotationFormat
import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackRecord, FeedbackSource}
import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.history.events.*
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.model.{InteractionEntry, InteractionInfo, InteractionScope}
import it.evadid.workbook.sync.{SyncConnection, UsageContext}
import it.evadid.workbook.sync.UpdateImportance.*
import munit.FunSuite

import java.time.Instant
import scala.scalajs.js

/** In the browser a field can hold `undefined`, which an optimized build reads without a check: such an event never
  * enters a history, and the guard finds it without reading through it (a development build fails fatally on that).
  */
class UndefinedEventFieldSpec extends FunSuite {
  private type Text = TextInteractionFormat.type
  private val at = Instant.parse("2026-06-01T08:00:00Z")

  /** `undefined` as an `S`: a cast to a type parameter is unchecked, as reads of an optimized build are. */
  private def undefinedAs[S]: S = (js.undefined: Any).asInstanceOf[S]

  private def withoutAnswer[F <: InteractionFormat](event: AnswerChangedEvent[F]): AnswerChangedEvent[F] =
    event.copy(newState = undefinedAs[InteractionFormat.State[F]])

  private def restoredWithoutAnswer[F <: InteractionFormat](event: AnswerRestoredEvent[F]): AnswerRestoredEvent[F] =
    event.copy(newState = undefinedAs[InteractionFormat.State[F]])

  private def withoutValue[A](format: AnnotationFormat[?, A]): FeedbackRecord[A] =
    FeedbackRecord[A](FeedbackSource.Annotation(format), InteractionFormat.referenceOf(TextInteractionFormat, "answer"),
      FeedbackOutcome.Completed(undefinedAs[A]), at)

  private def answerUndefined[F <: InteractionFormat](answers: InteractionController, interaction: WorkbookInteractionElement[F]): Unit =
    answers.setStateFromUserInteraction(interaction, undefinedAs[InteractionFormat.State[F]], MAJOR, at.plusSeconds(2))

  test("undefined counts as missing") {
    assert(InteractionEntry.isMissing(js.undefined))
    assert(!InteractionEntry.isMissing("value"))
  }

  test("an event whose answer or record value is undefined is found without reading through it and never enters a history") {
    val history = InteractionHistory(TextInteractionFormat, InteractionEvents(Set[InteractionEvent[Text]](AnswerChangedEvent[Text]("kept", at, MAJOR))))
    val incomplete = Seq[InteractionEvent[Text]](withoutAnswer(AnswerChangedEvent[Text]("answer", at, MAJOR)),
      restoredWithoutAnswer(AnswerRestoredEvent[Text]("answer", None, at, MINOR)),
      FeedbackEndedEvent[Text](withoutValue(AnnotationFormat.ProgramRunFormat)))
    assertEquals(incomplete.map(InteractionEvents.missingField), Seq(Some("newState"), Some("newState"), Some("record.outcome.value")))
    incomplete.foreach { event =>
      intercept[IllegalArgumentException](history.addEvent(event))
      intercept[IllegalArgumentException](InteractionEvents(Set(event)))
    }
    assertEquals(history.cleanedHistory().latestAnswer.map(_.value), Some("kept"))
  }

  test("a change that would add an event with an undefined answer is ignored with a warning; the answer stays") {
    val essay = TextInteraction(ElementId("essay"))
    val logger = SyncLogger(BasicLogger())
    val answers = InteractionController(State(InteractionInfo.empty(UsageContext(Application.Edusquirrel, Some(WorkbookId("workbook")), UserId("student")))))
    answers.bind(InteractionScope(UsageContext(Application.Edusquirrel, Some(WorkbookId("workbook")), UserId("student")), Seq(essay), SyncConnection.offline.copy(logger = logger)))
    answers.setStateFromUserInteraction(essay, "kept", MINOR, at)
    val before = answers.info
    answers.updateHistory(essay)(_.addEvent(withoutAnswer(AnswerChangedEvent[Text]("answer", at.plusSeconds(1), MAJOR))))
    intercept[IllegalArgumentException](answerUndefined(answers, essay))
    assertEquals(answers.info, before)
    assertEquals(answers.currentValue(essay), "kept")
    assertEquals(logger.getOut().split("Recovered from exception by: Ignored a change of essay_history").length - 1, 1)
  }
}
