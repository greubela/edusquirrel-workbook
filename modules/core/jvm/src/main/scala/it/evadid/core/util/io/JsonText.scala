package it.evadid.core.util.io

/** JSON text read and written exactly as `ujson.read` and `ujson.write` (compact) do, for texts that are long or read
  * and written often, such as stored interaction histories; on the JVM, ujson itself.
  */
object JsonText {
  /** The value `ujson.read` reads from `text`; malformed text fails as there. */
  def read(text: String): ujson.Value = ujson.read(text)

  /** The text `ujson.write` writes for `json`. */
  def write(json: ujson.Value): String = ujson.write(json)
}
