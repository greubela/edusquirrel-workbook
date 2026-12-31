package it.evadid.core.datastructures.number

/** A number as a drawing or a table shows it: all its digits with a decimal point, without an exponent or trailing
  * zeros.
  */
object DecimalText {
  def apply(value: BigDecimal): String = value.bigDecimal.stripTrailingZeros.toPlainString
}
