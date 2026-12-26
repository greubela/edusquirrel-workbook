package it.evadid.workbook.history.events

import it.evadid.core.util.crypto.Sha256

import java.nio.charset.StandardCharsets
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

  /** The same ID for the same `name` on every platform and device: a version 8 (custom) UUID from the first 128 bits
    * of the SHA-256 of `name` ([[Sha256]], as `java.util.UUID.nameUUIDFromBytes` needs MD5, which Scala.js lacks). For
    * events whose content `name` determines completely, e.g. a derived default answer.
    */
  def named(name: String): EventId = {
    val bytes = Sha256.digest(name.getBytes(StandardCharsets.UTF_8))

    def long(from: Int): Long = (from until from + 8).foldLeft(0L)((value, index) => (value << 8) | (bytes(index) & 0xffL))

    EventId(new UUID(long(0) & ~0xf000L | 0x8000L, long(8) & 0x3fffffffffffffffL | Long.MinValue).toString)
  }

  given ReadWriter[EventId] = readwriter[String].bimap(_.value, EventId(_))
}
