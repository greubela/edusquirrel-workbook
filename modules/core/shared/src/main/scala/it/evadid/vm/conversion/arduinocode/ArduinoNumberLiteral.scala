package it.evadid.vm.conversion.arduinocode

import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.types.NumericLiteral
import scala.util.Try

/** Arduino C's number spellings (hexadecimal, binary, octal, the suffixes `u`, `l`, `f`) become ordinary decimal literals
  * before binding, as Java's do ([[it.evadid.vm.conversion.javacode.JavaNumberLiteral]]).
  */
private[arduinocode] object ArduinoNumberLiteral {
  /** The kind and decimal text of the literal `source`, or why it has no shared value: beyond the finite or exact range. */
  def read(source: String): Either[UnsupportedReason, (ArduinoLiteralKind, String)] = Try {
    val radix = if source.startsWith("0x") || source.startsWith("0X") then 16
    else if source.startsWith("0b") || source.startsWith("0B") then 2 else 10
    val suffixes = if radix == 16 then "uUlL" else "uUlLfF"
    val raw = source.reverse.dropWhile(suffixes.contains(_)).reverse
    val decimal = radix == 10 && (raw.exists(".eE".contains(_)) || source.drop(raw.length).exists("fF".contains(_)))
    if decimal then {
      val value = raw.toDouble
      require(value.isFinite, "The number must be finite.")
      ArduinoLiteralKind.Decimal -> NumericLiteral.decimalText(value)
    } else {
      val base = if radix == 10 && raw.length > 1 && raw.startsWith("0") then 8 else radix
      val value = BigInt(if radix != 10 then raw.drop(2) else raw, base)
      require(value.abs <= BigInt("9007199254740991"), "The number exceeds the exact shared numeric range.")
      ArduinoLiteralKind.Integer -> value.toString
    }
  }.toEither.left.map(_ => UnsupportedReason.NumberOutOfRange(source))
}
