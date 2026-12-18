package it.evadid.vm.conversion.javacode

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.usage.BeUseValue
import it.evadid.vm.conversion.layer.PatternInfo
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral}

/** The true division of two whole numbers, which Java writes with one operand made a decimal (Java would truncate):
  * `7.0 / n` with a literal dividend, `n / 2.0` with a literal divisor, else `(double) n / m` ([[written]]). Binding
  * reads every such spelling (casts to `double`, whole decimal literals) as the division of the two whole numbers and
  * reports one written back otherwise ([[operands]]); a division of a decimal keeps its operands as written.
  */
private[conversion] object JavaWholeDivision {
  /** How an operand is written: as it is, cast to `double`, or as a literal with `.0`. */
  enum Spelling {
    case Plain, Cast, Decimal
  }

  /** How Java writes the true division of two whole numbers: the dividend's and the divisor's spelling. */
  def written(dividendLiteral: Boolean, divisorLiteral: Boolean): (Spelling, Spelling) =
    if dividendLiteral then (Spelling.Decimal, Spelling.Plain)
    else if divisorLiteral then (Spelling.Plain, Spelling.Decimal)
    else (Spelling.Cast, Spelling.Plain)

  /** Whether `value` is a whole-number literal, not negated (Java writes it with `.0`). */
  def wholeLiteral(value: BeExpression): Boolean = BeUseValue.wholeNumber(value).exists(_ >= 0)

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

  /** Relevant, as it changes what the program computes: Java's whole division of two numbers neither of which is known
    * (`n / d`) reads as the truncated true quotient, Python's, which differs from Java's only where Java overflows
    * (`Integer.MIN_VALUE / -1`). Read by [[JavaToNeutral]], reported by binding at its statement.
    */
  val computedAsPython: PatternInfo = PatternInfo("java-whole-division-computed-as-python", relevant = true,
    "Division of two unknown whole numbers: the program behaves as in Python (Integer.MIN_VALUE / -1 gives 2147483648 instead of -2147483648).",
    "Division zweier unbekannter Variablen: Programm verhält sich analog zu Python (Integer.MIN_VALUE / -1 ergibt 2147483648 statt -2147483648).",
    "Division de deux nombres entiers inconnus : le programme se comporte comme en Python (Integer.MIN_VALUE / -1 donne 2147483648 au lieu de -2147483648).")

  /** Relevant: written back, `(double) n / 2` reads `n / 2.0`. */
  val spelledOtherwise: PatternInfo = PatternInfo("java-whole-division-written-otherwise", relevant = true,
    "Java writes the true division of two whole numbers as 7.0 / n, n / 2.0 or (double) n / m: (double) n / 2 is written back as n / 2.0.",
    "Java schreibt die echte Division zweier ganzer Zahlen als 7.0 / n, n / 2.0 oder (double) n / m: (double) n / 2 wird als n / 2.0 zurückgeschrieben.", "Java écrit la vraie division de deux nombres entiers sous la forme 7.0 / n, n / 2.0 ou (double) n / m : (double) n / 2 est réécrit en n / 2.0.")
}
