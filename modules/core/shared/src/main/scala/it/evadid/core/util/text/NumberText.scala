package it.evadid.core.util.text

/** How a computed number reads as text where Python's `str` shows it: a whole number without decimals (`3`, as Python
  * writes an `int`), any other as the JVM writes a `Double`. Whole numbers beyond `Long` (2^63) keep that notation,
  * as they have no exact `Long`. The interpreter's `print`, turtle `write`, the console's turtle calls, Arduino's pin
  * names, spreadsheets ([[it.evadid.core.util.io.Spreadsheet]]) and the program data preview use it.
  */
object NumberText {
  private val longBound = math.pow(2, 63)

  def apply(value: Double): String = if value.isWhole && value.abs < longBound then value.toLong.toString else value.toString
}
