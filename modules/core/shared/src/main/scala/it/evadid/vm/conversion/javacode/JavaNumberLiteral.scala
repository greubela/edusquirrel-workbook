package it.evadid.vm.conversion.javacode

import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.types.NumericLiteral
import scala.util.Try

/** Java spellings become ordinary decimal literals before binding; declared variable widths stay in the syntax. */
private[javacode] object JavaNumberLiteral {
  /** The kind and decimal text of the literal `source`, or why it has no shared value: beyond the finite or exact range. */
  def read(source: String): Either[UnsupportedReason, (JavaLiteralKind, String)] = Try {
    val plain = source.replace("_", "")
    val radix = if plain.startsWith("0x") || plain.startsWith("0X") then 16
    else if plain.startsWith("0b") || plain.startsWith("0B") then 2 else 10
    val suffix = if radix != 10 then plain.lastOption.filter("lL".contains(_)) else plain.lastOption.filter("lLfFdD".contains(_))
    val raw = if suffix.nonEmpty then plain.dropRight(1) else plain
    val decimal = radix == 10 && (raw.exists(".eE".contains(_)) || suffix.exists("fFdD".contains(_)))
    if decimal then {
      val value = if suffix.exists("fF".contains(_)) then raw.toFloat.toDouble else raw.toDouble
      require(value.isFinite, "The number must be finite.")
      JavaLiteralKind.Decimal -> NumericLiteral.decimalText(value)
    } else {
      val base = if radix == 10 && raw.length > 1 && raw.startsWith("0") then 8 else radix
      val digits = if radix != 10 then raw.drop(2) else raw
      val unsigned = BigInt(digits, base)
      val bits = if suffix.nonEmpty then 64 else 32
      val value = if base != 10 && unsigned.testBit(bits - 1) then unsigned - (BigInt(1) << bits) else unsigned
      require(value.abs <= BigInt("9007199254740991"), "The number exceeds the exact shared numeric range.")
      JavaLiteralKind.Integer -> value.toString
    }
  }.toEither.left.map(_ => UnsupportedReason.NumberOutOfRange(source))
}
