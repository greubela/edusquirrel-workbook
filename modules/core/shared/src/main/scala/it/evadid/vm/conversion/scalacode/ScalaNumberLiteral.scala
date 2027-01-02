package it.evadid.vm.conversion.scalacode

import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.types.NumericLiteral
import scala.util.Try

/** Scala spellings become ordinary decimal literals before binding; declared variable widths stay in the syntax. */
private[scalacode] object ScalaNumberLiteral {
  /** The kind and decimal text of the literal `source`, or why it has no shared value: beyond the finite or exact range. */
  def read(source: String): Either[UnsupportedReason, (ScalaLiteralKind, String)] = Try {
    val plain = source.replace("_", "")
    val radix = if plain.startsWith("0x") || plain.startsWith("0X") then 16
    else if plain.startsWith("0b") || plain.startsWith("0B") then 2 else 10
    val suffix = if radix != 10 then plain.lastOption.filter("lL".contains(_)) else plain.lastOption.filter("lLfFdD".contains(_))
    val raw = if suffix.nonEmpty then plain.dropRight(1) else plain
    val decimal = radix == 10 && (raw.exists(".eE".contains(_)) || suffix.exists("fFdD".contains(_)))
    if decimal then {
      val value = if suffix.exists("fF".contains(_)) then raw.toFloat.toDouble else raw.toDouble
      require(value.isFinite, "The number must be finite.")
      ScalaLiteralKind.Decimal -> NumericLiteral.decimalText(value)
    } else {
      val digits = if radix != 10 then raw.drop(2) else raw
      val unsigned = BigInt(digits, radix)
      val bits = if suffix.nonEmpty then 64 else 32
      val value = if radix != 10 && unsigned.testBit(bits - 1) then unsigned - (BigInt(1) << bits) else unsigned
      require(value.abs <= BigInt("9007199254740991"), "The number exceeds the exact shared numeric range.")
      ScalaLiteralKind.Integer -> value.toString
    }
  }.toEither.left.map(_ => UnsupportedReason.NumberOutOfRange(source))
}
