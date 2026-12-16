package it.evadid.workbook.history.events

import java.util.UUID
import scala.util.Try
import upickle.default.*

/** Client-generated identity of one immutable interaction event: new content requires a new ID. */
case class EventId(value: String) {
  require(Try(UUID.fromString(value).toString == value).getOrElse(false),
    s"Interaction eventId must be a canonical UUID: $value")

  override def toString: String = value
}

object EventId {
  def random(): EventId = EventId(UUID.randomUUID().toString)

  given ReadWriter[EventId] = readwriter[String].bimap(_.value, EventId(_))
}
