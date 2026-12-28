package it.evadid.vm.conversion.cfamily

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.usage.BeUseValue

/** The true division of two whole numbers, which Java and Arduino C write with one operand made a decimal (they would
  * truncate): `7.0 / n` with a literal dividend, `n / 2.0` with a literal divisor, else `(double) n / m` ([[written]]).
  */
private[conversion] object WholeDivision {
  /** How an operand is written: as it is, cast to `double`, or as a literal with `.0`. */
  enum Spelling {
    case Plain, Cast, Decimal
  }

  /** How Java and Arduino C write the true division of two whole numbers: the dividend's and the divisor's spelling. */
  def written(dividendLiteral: Boolean, divisorLiteral: Boolean): (Spelling, Spelling) =
    if dividendLiteral then (Spelling.Decimal, Spelling.Plain)
    else if divisorLiteral then (Spelling.Plain, Spelling.Decimal)
    else (Spelling.Cast, Spelling.Plain)

  /** Whether `value` is a whole-number literal, not negated (written with `.0`). */
  def wholeLiteral(value: BeExpression): Boolean = BeUseValue.wholeNumber(value).exists(_ >= 0)

  /** The true division of the whole numbers `dividend` by `divisor`, each with its written form, one operand made a
    * decimal ([[written]]); `operand` writes an operand cast to `double`.
    */
  def write(dividend: (BeExpression, String), divisor: (BeExpression, String), operand: BeExpression => String): String = {
    def spelled(spelling: Spelling, value: (BeExpression, String)) = spelling match {
      case Spelling.Plain => value._2
      case Spelling.Cast => s"(double) ${operand(value._1)}"
      case Spelling.Decimal => s"${value._2}.0"
    }

    val (first, second) = written(wholeLiteral(dividend._1), wholeLiteral(divisor._1))
    s"${spelled(first, dividend)} / ${spelled(second, divisor)}"
  }
}
