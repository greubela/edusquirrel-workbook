package it.evadid.core.util.io

import scala.scalajs.js
import scala.util.Try
import upickle.default.{Reader, Writer}

/** The one way from JSON text to values and back: main code reads and writes JSON text only here, never with upickle's
  * own `read` and `write` ([[JsonTextUsageSpec]]). The values and texts are exactly those of upickle and ujson (compact
  * unless an indent is given).
  *
  * In the browser, ujson builds every string character by character. That is slow (a stored history of 5000 answers
  * took ~0.6 s to read) and leaves strings the engine keeps as trees of their characters, which every later copy (e.g.
  * into IndexedDB) or scan walks again. Here the engine's own `JSON.parse` and `JSON.stringify` read and write the text,
  * and upickle reads and writes the JSON tree between them and the values.
  */
object JsonText {
  /** `JSON.parse` would move keys that read as array indices to the front of their object. */
  private val indexKey = js.RegExp("\"(?:0|[1-9][0-9]*)\"\\s*:")
  /** `JSON.stringify` escapes lone surrogates; `ujson.write` keeps them. */
  private val loneSurrogate = js.RegExp("[\\uD800-\\uDBFF](?![\\uDC00-\\uDFFF])|(?:^|[^\\uD800-\\uDBFF])[\\uDC00-\\uDFFF]")

  /** The value upickle reads from `text`; malformed text fails as there. */
  def read[T](text: String)(using reader: Reader[T]): T = upickle.default.read[T](parse(text))

  /** The value upickle reads from `json`. */
  def read[T](json: ujson.Value)(using reader: Reader[T]): T = upickle.default.read[T](json)

  /** The text upickle writes for `value`. */
  def write[T](value: T, indent: Int = -1)(using writer: Writer[T]): String =
    if indent >= 0 then upickle.default.write(value, indent) else render(upickle.default.writeJs(value))

  /** The JSON tree `ujson.read` reads from `text`; malformed text fails as there. */
  def parse(text: String): ujson.Value =
    if indexKey.test(text) then ujson.read(text)
    else Try(js.JSON.parse(text)).fold(_ => ujson.read(text), parsed => ujson.WebJson.transform(parsed, ujson.Value))

  /** The text `ujson.write` writes for `json` (compact unless an indent is given), as one flat string. */
  def render(json: ujson.Value, indent: Int = -1): String = if indent >= 0 then ujson.write(json, indent) else {
    val pieces = js.Array[String]()

    def string(text: String): Unit =
      pieces.push(if loneSurrogate.test(text) then ujson.write(ujson.Str(text)) else js.JSON.stringify(text))

    def value(json: ujson.Value): Unit = json match {
      case ujson.Str(text) => string(text)
      case ujson.Obj(fields) =>
        pieces.push("{")
        var first = true
        fields.foreach { (key, field) =>
          if !first then pieces.push(",")
          first = false
          string(key)
          pieces.push(":")
          value(field)
        }
        pieces.push("}")
      case ujson.Arr(items) =>
        pieces.push("[")
        var first = true
        items.foreach { item =>
          if !first then pieces.push(",")
          first = false
          value(item)
        }
        pieces.push("]")
      case other => pieces.push(ujson.write(other))
    }

    value(json)
    pieces.join("")
  }
}
