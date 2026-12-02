package it.evadid.vm.types

/** Decimal spelling keeps its type even where Double.toString omits the decimal point (Scala.js). */
object NumericLiteral {
  def decimalText(value: Double): String = {
    require(value.isFinite, "The number must be finite.")
    val text = if value == 0.0 && 1.0 / value < 0 then "-0.0" else value.toString
    if text.exists(".eE".contains(_)) then text else text + ".0"
  }
}
