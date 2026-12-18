package it.evadid.core.util.io

import upickle.default.{Reader, Writer}

/** The one way from JSON text to values and back: main code reads and writes JSON text only here, never with upickle's
  * own `read` and `write` ([[JsonTextUsageSpec]]). On the JVM, upickle and ujson themselves, which read and write text
  * directly; the browser's version uses the engine's own JSON.
  */
object JsonText {
  /** The value upickle reads from `text`; malformed text fails as there. */
  def read[T](text: String)(using reader: Reader[T]): T = upickle.default.read[T](text)

  /** The value upickle reads from `json`. */
  def read[T](json: ujson.Value)(using reader: Reader[T]): T = upickle.default.read[T](json)

  /** The text upickle writes for `value`. */
  def write[T](value: T, indent: Int = -1)(using writer: Writer[T]): String = upickle.default.write(value, indent)

  /** The JSON tree `ujson.read` reads from `text`; malformed text fails as there. */
  def parse(text: String): ujson.Value = ujson.read(text)

  /** The text `ujson.write` writes for `json` (compact unless an indent is given). */
  def render(json: ujson.Value, indent: Int = -1): String = ujson.write(json, indent)
}
