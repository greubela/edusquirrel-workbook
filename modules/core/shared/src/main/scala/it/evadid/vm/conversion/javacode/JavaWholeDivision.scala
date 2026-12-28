package it.evadid.vm.conversion.javacode

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.usage.BeUseValue
import it.evadid.vm.conversion.cfamily.WholeDivision
import it.evadid.vm.conversion.layer.PatternInfo
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral}

/** How binding reads Java's true division of two whole numbers, written with one operand made a decimal
  * ([[WholeDivision]]): every such spelling (casts to `double`, whole decimal literals) as the division of the two whole
  * numbers, reporting one written back otherwise ([[operands]]); a division of a decimal keeps its operands as written.
  */
private[conversion] object JavaWholeDivision {
  import WholeDivision.{Spelling, wholeLiteral, written}

  /** The whole number `value` writes, and how: itself, a whole number cast to `double` or a whole decimal literal. */
  private def whole(value: BeExpression): Option[(BeExpression, Spelling)] = value match {
    case BeUseValue(BeDataValueLiteral(raw), _) if raw.matches("[0-9]+\\.0") =>
      Some(BeUseValue(BeDataValueLiteral(raw.stripSuffix(".0")), None) -> Spelling.Decimal)
    case other if other.staticInformationExpression.staticType == BeDataType.Int => Some(other -> Spelling.Plain)
    case other => JavaImplicitWidening.converted(other).map(_ -> Spelling.Cast)
  }

  /** The two whole numbers a Java division of `dividend` by `divisor` divides truly, where one operand is written as a
    * decimal only for Java's sake, and whether Java writes the division otherwise ([[written]]).
    */
  def operands(dividend: BeExpression, divisor: BeExpression): Option[(BeExpression, BeExpression, Boolean)] =
    for {
      (left, leftSpelling) <- whole(dividend)
      (right, rightSpelling) <- whole(divisor)
      if leftSpelling != Spelling.Plain || rightSpelling != Spelling.Plain
    } yield (left, right, written(wholeLiteral(left), wholeLiteral(right)) != (leftSpelling, rightSpelling))

  /** Relevant: written back, `(double) n / 2` reads `n / 2.0`. */
  val spelledOtherwise: PatternInfo = PatternInfo("java-whole-division-written-otherwise", relevant = true)
}
