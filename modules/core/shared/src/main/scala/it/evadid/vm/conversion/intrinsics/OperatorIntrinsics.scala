package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.code.usage.{BeFunctionCall, BeUseValue}
import it.evadid.vm.types.BeDataValueLiteral
import it.evadid.vm.conversion.neutral.NeutralOperator
import it.evadid.vm.conversion.neutral.NeutralExpression as E

/** Operators a language writes as calls: powers, floor division, the signed remainder, the floating-point quotient
  * and Java's arithmetic helper.
  */
private[vm] object OperatorIntrinsics extends IntrinsicTheme {
  /** Java's spellings of shared operators that Java writes differently; identity comparison (`is`) is `==` on
    * references, so it is written but not read so.
    */
  val javaOperators: Map[String, String] = Map("&&" -> "and", "||" -> "or", "!" -> "not")

  /** How Java writes the shared operator `symbol`. */
  def javaOperator(symbol: String): String = (javaOperators.map(_.swap) ++ Map("is" -> "==", "is not" -> "!=")).getOrElse(symbol, symbol)

  /** The class of Java's arithmetic helper, a library definition ([[it.evadid.vm.conversion.dependencies.KnownDependencies.modulo]]). */
  val javaArithmeticClass: String = "WorkbookMath"

  /** The shared operators Java writes as methods of its arithmetic helper, by method. */
  private val javaArithmeticHelpers: Map[String, String] = Map("modulo" -> "%", "signedRemainder" -> "fmod", "divide" -> "/", "floorDivide" -> "//")

  /** The method of Java's arithmetic helper an operator call is written with, if any: a division by a nonzero literal
    * stays `/`.
    */
  def javaArithmeticHelper(call: BeFunctionCall): Option[String] = {
    val symbol = call.funcDef.functionTypeInfo.displayName.universalInterpretation()
    val hasNonzeroLiteral = call.arguments.lift(1).exists {
      case BeUseValue(BeDataValueLiteral(raw), _) => raw.toDoubleOption.exists(value => value.isFinite && value != 0)
      case _ => false
    }
    Option.unless(symbol == "/" && hasNonzeroLiteral)(javaArithmeticHelpers.collectFirst { case (method, `symbol`) => method }).flatten
  }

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
  ) ++ javaArithmeticHelpers.toSeq.map((method, symbol) =>
    // The arithmetic helper is a dependency: its calls are the shared operators unless the program defines its own class.
    IntrinsicSpelling(Java, Seq(javaArithmeticClass, method), Some(2), Some(javaArithmeticClass), binary(NeutralOperator.bySymbol(symbol).get)))
}
