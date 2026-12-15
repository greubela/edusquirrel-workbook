package it.evadid.workbook.history.events

import it.evadid.core.util.io.serializer.DefaultSerializer.given
import it.evadid.workbook.sync.UpdateImportance
import upickle.default.ReadWriter

import java.time.Instant

/** What an event is without its content: enough to order answers ([[EventMetadata.order]]), to pick the latest one
  * and to decide what to load, for events whose content is not (yet) held, e.g. those a destination only reports.
  */
final case class EventMetadata(eventId: EventId, timestamp: Instant, kind: EventKind, importance: UpdateImportance)
    derives ReadWriter

enum EventKind derives ReadWriter {
  case Answer, Grading, Scaffolding, Annotation
}

object EventMetadata {
  def of(event: InteractionEvent[?]): EventMetadata = EventMetadata(event.eventId, event.timestamp, kindOf(event), event.updateImportance)

  private def kindOf(event: InteractionEvent[?]): EventKind = event match {
    case _: AnswerEvent[?] => EventKind.Answer
    case _: GradingEvent[?] => EventKind.Grading
    case _: ScaffoldingEvent[?] => EventKind.Scaffolding
    case _: AnnotationEvent[?] => EventKind.Annotation
  }

  /** Answers in time order. Answers may share a time (a coarse clock, as Scala.js's, gives a draft and the answer
    * recorded right after it, or an answer and its commit, the same one): the more important one is then the later,
    * and among equally important ones their IDs decide, so that every device agrees which is the latest. The one
    * place that orders answers; [[it.evadid.workbook.history.InteractionHistory.latest]] applies it to events.
    */
  def order(metadata: EventMetadata): (Instant, Int, String) = order(metadata.timestamp, metadata.importance, metadata.eventId.value)

  def order(timestamp: Instant, importance: UpdateImportance, eventId: String): (Instant, Int, String) =
    (timestamp, importance.ordinal, eventId)

  /** The latest answer among `events` by [[order]], from their metadata alone. */
  def latestAnswer(events: Iterable[EventMetadata]): Option[EventMetadata] =
    events.filter(_.kind == EventKind.Answer).maxByOption(order)
}
