package it.evadid.vm.conversion.cfamily

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.usage.{BeFunctionCall, BeUseValue}
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral}

/** The true division of two whole numbers, which Java and Arduino C write with one operand made a decimal (they would
  * truncate): `7.0 / n` with a literal dividend, `n / 2.0` with a literal divisor, else `(double) n / m` ([[written]]).
  * Binding reads every such spelling as the division of the two whole numbers ([[operands]]), and each language's
  * written forms report one written back otherwise; a division of a decimal keeps its operands as written.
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

  /** The whole number that `value` converts to a decimal explicitly (`float(n)`, `(double) n`), if it does. */
  def converted(value: BeExpression): Option[BeExpression] = value match {
    case call: BeFunctionCall if call.signature.intrinsic.contains(BeIntrinsic.ToNumber) && call.arguments.size == 1 &&
      call.arguments.head.staticInformationExpression.staticType == BeDataType.Int => call.arguments.headOption
    case _ => None
  }

  /** The whole number `value` writes, and how: itself, a whole number cast to `double` or a whole decimal literal. */
  private def whole(value: BeExpression): Option[(BeExpression, Spelling)] = value match {
    case BeUseValue(BeDataValueLiteral(raw), _) if raw.matches("[0-9]+\\.0") =>
      Some(BeUseValue(BeDataValueLiteral(raw.stripSuffix(".0")), None) -> Spelling.Decimal)
    case other if other.staticInformationExpression.staticType == BeDataType.Int => Some(other -> Spelling.Plain)
    case other => converted(other).map(_ -> Spelling.Cast)
  }

  /** The two whole numbers a division of `dividend` by `divisor` divides truly, where one operand is written as a
    * decimal only for C's sake, and whether the division is written back otherwise ([[written]]).
    */
  def operands(dividend: BeExpression, divisor: BeExpression): Option[(BeExpression, BeExpression, Boolean)] =
    for {
      (left, leftSpelling) <- whole(dividend)
      (right, rightSpelling) <- whole(divisor)
      if leftSpelling != Spelling.Plain || rightSpelling != Spelling.Plain
    } yield (left, right, written(wholeLiteral(left), wholeLiteral(right)) != (leftSpelling, rightSpelling))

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
