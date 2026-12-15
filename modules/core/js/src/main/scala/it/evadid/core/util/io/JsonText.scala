package it.evadid.core.util.io

import scala.scalajs.js

/** JSON text read and written exactly as `ujson.read` and `ujson.write` (compact) do, for texts that are long or read
  * and written often, such as stored interaction histories.
  *
  * In the browser, ujson builds every string character by character. That is slow and leaves strings the engine keeps
  * as trees of their characters, which every later copy (e.g. into IndexedDB) or scan walks again. Here the engine's own
  * `JSON.parse` and `JSON.stringify` do the work and return flat strings.
  */
object JsonText {
  /** `JSON.parse` would move keys that read as array indices to the front of their object. */
  private val indexKey = js.RegExp("\"(?:0|[1-9][0-9]*)\"\\s*:")
  /** `JSON.stringify` escapes lone surrogates; `ujson.write` keeps them. */
  private val loneSurrogate = js.RegExp("[\\uD800-\\uDBFF](?![\\uDC00-\\uDFFF])|(?:^|[^\\uD800-\\uDBFF])[\\uDC00-\\uDFFF]")

  /** The value `ujson.read` reads from `text`; malformed text fails as there. */
  def read(text: String): ujson.Value =
    if indexKey.test(text) then ujson.read(text)
    else scala.util.Try(js.JSON.parse(text)).fold(_ => ujson.read(text), parsed => ujson.WebJson.transform(parsed, ujson.Value))

  /** The text `ujson.write` writes for `json`, as one flat string. */
  def write(json: ujson.Value): String = {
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
