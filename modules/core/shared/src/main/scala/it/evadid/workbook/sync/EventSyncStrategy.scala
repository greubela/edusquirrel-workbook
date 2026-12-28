package it.evadid.workbook.sync

import it.evadid.core.util.io.serializer.DefaultSerializer.given
import it.evadid.workbook.abstractions.{InteractionFormat, StateReference}
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.{AnswerEvent, FeedbackEvent, InteractionEvent, InteractionEvents}

import java.time.Instant
import upickle.default.*
import upickle.implicits.key

/** Applies uniformly to answers, grading and scaffolding, without removing related events implicitly. */

/** `stateOf` names the answer an event belongs to, as its history derives it. */
sealed trait EventSyncStrategy derives ReadWriter {
  def selectEvents[F <: InteractionFormat](events: Set[InteractionEvent[F]], stateOf: InteractionEvent[F] => StateReference): Set[InteractionEvent[F]]
}

object EventSyncStrategy {
  @key("SYNC_EVERYTHING")
  case object SYNC_EVERYTHING extends EventSyncStrategy {
    override def selectEvents[F <: InteractionFormat](events: Set[InteractionEvent[F]], stateOf: InteractionEvent[F] => StateReference) = events
  }

  /** Send every answer that is not TEMPORARY with all its feedback lifecycle events: what servers receive. A TEMPORARY
    * answer is not sent until a later answer or an explicit sync commits it.
    */
  @key("SYNC_SETTLED")
  case object SYNC_SETTLED extends EventSyncStrategy {
    override def selectEvents[F <: InteractionFormat](events: Set[InteractionEvent[F]], stateOf: InteractionEvent[F] => StateReference): Set[InteractionEvent[F]] =
      events.filter(withAnswerOf(answers(events).filter(_.updateImportance != UpdateImportance.TEMPORARY), stateOf))
  }

  /** Send the latest answer of any importance with all its feedback lifecycle events, e.g. for local storage. */
  @key("SYNC_LAST")
  case object SYNC_LAST extends EventSyncStrategy {
    override def selectEvents[F <: InteractionFormat](events: Set[InteractionEvent[F]], stateOf: InteractionEvent[F] => StateReference): Set[InteractionEvent[F]] = {
      events.filter(withAnswerOf(latest(answers(events)), stateOf))
    }
  }

  /** Whether an event belongs to one of the `selected` answers: an answer event holding the same answer (compared by
    * value), or a feedback event referring to it. Only the selected answers are fingerprinted, and only when feedback
    * asks, never every answer of the history ([[it.evadid.workbook.history.InteractionHistory.stateOf]]).
    */
  private def withAnswerOf[F <: InteractionFormat](selected: Set[AnswerEvent[F]], stateOf: InteractionEvent[F] => StateReference)
  : InteractionEvent[F] => Boolean = {
    lazy val references = selected.map(stateOf)
    {
      case answer: AnswerEvent[F] => selected.exists(_.newState == answer.newState)
      case feedback: FeedbackEvent[F] => references(stateOf(feedback))
    }
  }

  private def answers[F <: InteractionFormat](events: Set[InteractionEvent[F]]): Set[AnswerEvent[F]] =
    events.collect { case event: AnswerEvent[F] => event }

  /** Answers tied for the latest timestamp among those that count ([[InteractionHistory.counted]]). */
  private def latest[F <: InteractionFormat](answers: Set[AnswerEvent[F]]): Set[AnswerEvent[F]] =
    InteractionEvents.latestTies(InteractionHistory.counted(answers))

}
