package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.neutral.NeutralOperator
import it.evadid.vm.conversion.neutral.NeutralExpression as E

/** Operators a language writes as calls: powers, floor division and the signed remainder. */
private[vm] object OperatorIntrinsics extends IntrinsicTheme {
  /** Java's spellings of shared operators that Java writes differently; identity comparison (`is`) is `==` on
    * references, so it is written but not read so.
    */
  val javaOperators: Map[String, String] = Map("&&" -> "and", "||" -> "or", "!" -> "not")

  /** The shared operator Java's or Arduino C's `symbol` means (`&&` is `and`), if it has a shared meaning. */
  def readCFamily(symbol: String): Option[NeutralOperator] = NeutralOperator.bySymbol(javaOperators.getOrElse(symbol, symbol))

  /** How Java writes the shared operator `symbol`. */
  def javaOperator(symbol: String): String = (javaOperators.map(_.swap) ++ Map("is" -> "==", "is not" -> "!=")).getOrElse(symbol, symbol)

  /** The arithmetic operators by how tightly Java and Python bind them, all from left to right. */
  private val arithmetic: Map[String, Int] = Map("+" -> 1, "-" -> 1, "*" -> 2, "/" -> 2, "//" -> 2, "%" -> 2)

  /** Whether the writers write an operation with the binary operator `inner` as argument `index` of the binary
    * operator `outer` without the parentheses they put around an operator call: an arithmetic operation that binds more
    * tightly, or as tightly on the left (`a - b + c`, `a + b * c`, but `a - (b - c)`). Comparisons, logic, powers and
    * unary operators keep theirs. Java's reading reports the parentheses it leaves out by this rule too.
    */
  def bare(outer: String, index: Int, inner: String): Boolean = (arithmetic.get(outer), arithmetic.get(inner)) match {
    case (Some(outside), Some(inside)) => inside > outside || inside == outside && index == 0
    case _ => false
  }

  /** Whether the writers write `operand`, argument `index` of the binary operator `outer`, without parentheses. */
  def bare(outer: String, index: Int, operand: BeExpression): Boolean = operand match {
    case call: BeFunctionCall if call.arguments.size == 2 => call.operatorSymbol.exists(bare(outer, index, _))
    case _ => false
  }

  import IntrinsicTheme.binary

  /** These APIs always return a decimal value, even with whole arguments. */
  private def decimalBinary(operator: NeutralOperator): IntrinsicMeaning = binary(operator).copy(of = {
    case Seq(left, right) => Some(E.Binary(operator, IntrinsicTheme.call(BeIntrinsic.ToNumber, left), right))
    case _ => None
  })

  /** `meaning` of a call that the language also writes as an operator, which programs use instead. */
  private def ownOperator(meaning: IntrinsicMeaning): IntrinsicMeaning = meaning.copy(functions = Set.empty)

  override val spellings: Seq[IntrinsicSpelling] = Seq(
    IntrinsicSpelling(Java, Seq("Math", "floorDiv"), Some(2), None, binary(NeutralOperator.FloorDivide)),
    IntrinsicSpelling(Java, Seq("Math", "floorMod"), Some(2), None, binary(NeutralOperator.Remainder)),
    // The Java printer spells Python's floor division and power with java.lang.Math.
    IntrinsicSpelling(Java, Seq("Math", "floor"), Some(1), None, binary(NeutralOperator.FloorDivide).copy(of = {
      case Seq(E.Binary(NeutralOperator.Divide, left, right)) => Some(E.Binary(NeutralOperator.FloorDivide, left, right))
      case Seq(truncated@E.Call(Seq("int"), Seq(_))) => Some(truncated)
      case _ => None
    })),
    IntrinsicSpelling(Java, Seq("Math", "pow"), Some(2), None, decimalBinary(NeutralOperator.Power)),
    IntrinsicSpelling(Python, Seq("pow"), Some(2), None, ownOperator(binary(NeutralOperator.Power))),
    IntrinsicSpelling(Python, Seq("math", "pow"), Some(2), None, ownOperator(decimalBinary(NeutralOperator.Power))),
    IntrinsicSpelling(Python, Seq("math", "fmod"), Some(2), None, decimalBinary(NeutralOperator.Fmod))
  )
}
