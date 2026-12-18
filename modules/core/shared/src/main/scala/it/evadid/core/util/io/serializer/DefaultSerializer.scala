package it.evadid.core.util.io.serializer

import it.evadid.core.util.io.JsonText
import it.evadid.core.util.crypto.ContentIdentity
import it.evadid.core.util.io.Serializer
import it.evadid.distribution.command.*
import upickle.ReadWriter
import upickle.default.*

import java.time.Instant
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale
import it.evadid.core.util.error.SerializedException

object DefaultSerializer {

  private val instantFormat = new DateTimeFormatterBuilder().appendInstant(9).toFormatter(Locale.ROOT)

  /** The one text form of a point in time: ISO 8601 in UTC with exactly nine fractional digits,
    * e.g. `2026-11-28T12:00:00.000000000Z`. Four-digit years sort chronologically as text.
    */
  def instantText(instant: Instant): String = instantFormat.format(instant)

  /** The one codec of points in time, written as [[instantText]]. */
  given instantReadWriter: ReadWriter[Instant] =
  upickle.default.readwriter[String].bimap[Instant](instantText, Instant.parse)

  /** A set written as an array in one order, by the canonical text of its items' JSON ([[ContentIdentity.text]]), so
    * that equal sets are written alike wherever and however they were built: an answer's fingerprint is its written JSON
    * ([[it.evadid.workbook.abstractions.InteractionFormat]]). Read in any order. upickle writes sets in iteration order,
    * so a type's derived codec takes this one from a given beside it, `given ReadWriter[Set[Int]] =
    * canonicalSet(readwriter[Int])`. `item` is passed explicitly (a by-name implicit search would join upickle's number
    * and text codecs from the unfinished codec itself) and by name, so that a recursive type's sets take its own codec
    * (a union of data types).
    */
  def canonicalSet[T](item: => ReadWriter[T]): ReadWriter[Set[T]] = {
    lazy val items = item
    upickle.default.readwriter[ujson.Value].bimap[Set[T]](
      set => ujson.Arr.from(set.toSeq.map(writeJs(_)(using items)).sortBy(ContentIdentity.text)),
      json => json.arr.iterator.map(JsonText.read[T](_)(using items)).toSet)
  }

  /** A map whose keys are not text, written as upickle writes it (an array of `[key, value]` pairs) in one order, by
    * the canonical text of the keys' JSON, as [[canonicalSet]]. Maps with text keys are JSON objects, whose canonical
    * text orders their members itself. Codecs are passed as to [[canonicalSet]].
    */
  def canonicalMap[K, V](key: => ReadWriter[K], value: => ReadWriter[V]): ReadWriter[Map[K, V]] = {
    lazy val keys = key
    lazy val values = value
    upickle.default.readwriter[ujson.Value].bimap[Map[K, V]](
      map => ujson.Arr.from(map.toSeq.map((k, v) => (writeJs(k)(using keys), v)).sortBy((k, _) => ContentIdentity.text(k))
        .map((k, v) => ujson.Arr(k, writeJs(v)(using values)))),
      json => json.arr.iterator.map(pair => JsonText.read[K](pair(0))(using keys) -> JsonText.read[V](pair(1))(using values)).toMap)
  }

  lazy val serializerExceptionS: Serializer[SerializedException] = Serializer.fromUpickleJson(using SerializedException.derived$ReadWriter)
  /** Any error as its saved [[SerializedException]] (messages only). */
  lazy val serializerException: Serializer[Throwable] = serializerExceptionS.map[Throwable](identity, SerializedException(_))

  val serializerJsonStringMap: Serializer[Map[String, String]] = Serializer.fromUpickleJson[Map[String, String]]

}
