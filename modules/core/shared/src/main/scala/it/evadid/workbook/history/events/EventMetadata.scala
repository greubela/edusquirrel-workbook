package it.evadid.workbook.history.events

import it.evadid.core.util.io.serializer.DefaultSerializer.given
import it.evadid.workbook.abstractions.StateReference
import it.evadid.workbook.abstractions.feedback.FeedbackSource
import it.evadid.workbook.sync.UpdateImportance
import upickle.default.ReadWriter

import java.time.Instant

/** What an event is without its content: enough to order answers ([[EventMetadata.order]]), to pick the latest one,
  * to place it in the answer navigation and to decide what to load, for events whose content is not (yet) held, e.g.
  * those a destination only reports or the holding rule released.
  *
  * `reference` names the answer the event belongs to (an answer's own, the one feedback refers to), so that answers
  * compare without their content; `restoredFrom` is set for a restoration ([[AnswerRestoredEvent]]). Both are None
  * where the writer did not derive them (a reader that does not decode the event, a destination of an earlier version).
  */
final case class EventMetadata(eventId: EventId, timestamp: Instant, kind: EventKind, importance: UpdateImportance,
    reference: Option[StateReference] = None, restoredFrom: Option[Restoration] = None) derives ReadWriter

/** What a restoration returns to: a written answer, or the exercise's default (`None`). */
final case class Restoration(eventId: Option[EventId]) derives ReadWriter

enum EventKind derives ReadWriter {
  case Answer, Grading, Scaffolding, Annotation
}

object EventKind {
  def of(event: InteractionEvent[?]): EventKind = event match {
    case _: AnswerEvent[?] => Answer
    case sourced: SourcedFeedbackEvent[?] => of(sourced.source)
  }

  /** The kind of the events of feedback from `source`. */
  def of(source: FeedbackSource[?]): EventKind = source match {
    case FeedbackSource.Annotation(_) => Annotation
    case _: FeedbackSource.Hint[?] => Scaffolding
    case _: FeedbackSource.Grading[?] => Grading
  }
}

object EventMetadata {
  /** The metadata of `event`, which belongs to the answer `reference` names ([[it.evadid.workbook.history.InteractionHistory.stateOf]]). */
  def of(event: InteractionEvent[?], reference: StateReference): EventMetadata =
    EventMetadata(event.eventId, event.timestamp, EventKind.of(event), event.updateImportance, Some(reference), event match {
      case restored: AnswerRestoredEvent[?] => Some(Restoration(restored.restoredFrom))
      case _ => None
    })


  /** Answers in time order. Answers may share a time (a coarse clock, as Scala.js's, gives a draft and the answer
    * recorded right after it, or an answer and its commit, the same one): the more important one is then the later,
    * and among equally important ones their IDs decide, so that every device agrees which is the latest. The one
    * place that orders answers; [[it.evadid.workbook.history.InteractionHistory.latest]] applies it to events.
    */
  def order(metadata: EventMetadata): (Instant, Int, String) = order(metadata.timestamp, metadata.importance, metadata.eventId.value)

  def order(event: InteractionEvent[?]): (Instant, Int, String) = order(event.timestamp, event.updateImportance, event.eventId.value)

  def order(timestamp: Instant, importance: UpdateImportance, eventId: String): (Instant, Int, String) =
    (timestamp, importance.ordinal, eventId)

  /** The latest answer among `events` by [[order]], from their metadata alone. */
  def latestAnswer(events: Iterable[EventMetadata]): Option[EventMetadata] =
    events.filter(_.kind == EventKind.Answer).maxByOption(order)
}
