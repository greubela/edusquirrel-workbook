package it.evadid.vm.conversion.javacode

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.usage.{BeFunctionCall, BeUseValue}
import it.evadid.vm.conversion.layer.PatternInfo
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral}

/** Where Java widens a whole number to a decimal by itself: a `double` variable's value and a `double` method's result.
  * The shared tree converts such a value explicitly (`float(n)`), as other languages need; Java writes it there as Java
  * is usually written, without the cast (`double x = n`, [[widened]]), so a cast in that place is not written back
  * ([[castLeftOut]], reported by binding, which knows the types).
  */
private[conversion] object JavaImplicitWidening {
  /** The whole number that `value`, in a place that takes a `wanted` value, is or converts to a decimal: Java writes it
    * there as the whole number, without a cast. A whole-number literal is written as a decimal instead (`3.0`).
    */
  def widened(value: BeExpression, wanted: BeDataType): Option[BeExpression] = (value, wanted) match {
    case (BeUseValue(_: BeDataValueLiteral, _), _) => None
    case (_, BeDataType.Numeric) => converted(value).map(whole => widened(whole, wanted).getOrElse(whole))
      .orElse(Some(value).filter(_.staticInformationExpression.staticType == BeDataType.Int))
    case _ => None
  }

  /** The whole number that `value` converts to a decimal explicitly (`float(n)`, Java's `(double) n`), if it does. */
  def converted(value: BeExpression): Option[BeExpression] = value match {
    case call: BeFunctionCall if call.funcDef.intrinsic.contains(BeIntrinsic.ToNumber) && call.arguments.size == 1 &&
      call.arguments.head.staticInformationExpression.staticType == BeDataType.Int => call.arguments.headOption
    case _ => None
  }

  /** Relevant: written back, `double x = (double) n` reads `double x = n`. */
  val castDropped: PatternInfo = PatternInfo("java-widening-cast-left-out", relevant = true,
    "Java widens a whole number to a decimal by itself in a double variable or result: double x = (double) n is written back as double x = n.",
    "Java macht eine ganze Zahl in einer double-Variable oder einem double-Ergebnis selbst zur Dezimalzahl: double x = (double) n wird als double x = n zurückgeschrieben.", "Java convertit de lui-même un nombre entier en décimal dans une variable ou un résultat double : double x = (double) n est réécrit en double x = n.")

  /** Whether `value`, put where a `wanted` value is taken, converts a whole number to a decimal explicitly and is
    * written back without the conversion ([[widened]]).
    */
  def castLeftOut(value: BeExpression, wanted: BeDataType): Boolean = converted(value).nonEmpty && widened(value, wanted).nonEmpty
}
