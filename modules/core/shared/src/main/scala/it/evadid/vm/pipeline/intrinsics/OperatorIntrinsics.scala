package it.evadid.vm.pipeline.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.pipeline.neutral.NeutralOperator
import it.evadid.vm.pipeline.neutral.NeutralExpression as E

/** Operators a language writes as calls: powers, floor division, the signed remainder, the floating-point quotient
  * and Java's arithmetic helper.
  */
object OperatorIntrinsics extends IntrinsicTheme {
  /** Java's spellings of shared operators that Java writes differently; identity comparison (`is`) is `==` on
    * references, so it is written but not read so.
    */
  val javaOperators: Map[String, String] = Map("&&" -> "and", "||" -> "or", "!" -> "not")

  /** How Java writes the shared operator `symbol`. */
  def javaOperator(symbol: String): String = (javaOperators.map(_.swap) ++ Map("is" -> "==", "is not" -> "!=")).getOrElse(symbol, symbol)

  import IntrinsicTheme.binary

  /** These APIs always return a decimal value, even with whole arguments. */
  private def decimalBinary(operator: NeutralOperator): Seq[E] => Option[E] = {
    case Seq(left, right) => Some(E.Binary(operator, E.Call(Seq("float"), Seq(left)), right))
    case _ => None
  }

  override val spellings: Seq[IntrinsicSpelling] = Seq(
    IntrinsicSpelling(Java, Seq("Math", "floorDiv"), Some(2), None, binary(NeutralOperator.FloorDivide)),
    IntrinsicSpelling(Java, Seq("Math", "floorMod"), Some(2), None, binary(NeutralOperator.Remainder)),
    // The Java printer spells Python's floor division and power with java.lang.Math.
    IntrinsicSpelling(Java, Seq("Math", "floor"), Some(1), None, {
      case Seq(E.Binary(NeutralOperator.Divide, left, right)) => Some(E.Binary(NeutralOperator.FloorDivide, left, right))
      case Seq(truncated @ E.Call(Seq("int"), Seq(_))) => Some(truncated)
      case _ => None
    }),
    IntrinsicSpelling(Java, Seq("Math", "pow"), Some(2), Some("Math"), decimalBinary(NeutralOperator.Power)),
    IntrinsicSpelling(Python, Seq("pow"), Some(2), Some("pow"), binary(NeutralOperator.Power)),
    IntrinsicSpelling(Python, Seq("math", "pow"), Some(2), Some("math"), decimalBinary(NeutralOperator.Power)),
    IntrinsicSpelling(Python, Seq("math", "fmod"), Some(2), Some("math"), decimalBinary(NeutralOperator.Fmod)),
    // The Python printer's helper for the floating-point quotient, a library definition.
    IntrinsicSpelling(Python, Seq("ieee_divide"), Some(2), Some("ieee_divide"), binary(NeutralOperator.Quotient))
  ) ++ KnownDependencies.arithmeticMethods.toSeq.map((method, symbol) =>
    // The arithmetic helper is a dependency: its calls are the shared operators unless the program defines its own class.
    IntrinsicSpelling(Java, Seq("WorkbookMath", method), Some(2), Some("WorkbookMath"), binary(NeutralOperator.bySymbol(symbol).get)))
}
