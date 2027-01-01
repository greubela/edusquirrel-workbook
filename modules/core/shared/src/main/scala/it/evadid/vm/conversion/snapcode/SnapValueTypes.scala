package it.evadid.vm.conversion.snapcode

import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.binding.TypeEvidence
import it.evadid.vm.conversion.binding.TypeEvidence.literal
import it.evadid.vm.conversion.neutral.{NeutralExpression, NeutralListOperation, NeutralOperator}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.types.BeDataType

/** The types Snap's source declares, read on the neutral layer: those of `variables` (by [[SnapValueTypes.key]]; the
  * meta information's, a block's slots and header) and of the blocks' `results` (by block name and number of inputs,
  * which tells overloads apart). The inference types the rest ([type inference](../../../../../../../../../docs/architecture/type-inference.md)).
  */
final case class SnapValueTypes(variables: Map[String, BeDataType], results: Map[(String, Int), BeDataType]) {

  import SnapValueTypes.*

  /** These types with the variables `typed` (by Snap name) added, hiding variables of their names. */
  def withVariables(typed: Iterable[(String, BeDataType)]): SnapValueTypes =
    copy(variables = variables ++ typed.map((name, dataType) => key(name) -> dataType))

  def variable(name: String): BeDataType = variables.getOrElse(key(name), BeDataType.AnyType)

  /** The type the variable `name` is declared with, if any. */
  def declared(name: String): Option[BeDataType] = Some(variable(name)).filterNot(_ == BeDataType.AnyType)

  /** The type a value's form or what it reads gives it; Snap's operators are untyped here. */
  def static(value: NeutralExpression): BeDataType = value match {
    case E.Literal(raw) => literal(raw)
    case E.Name(name) => variable(name)
    case E.Call(path, arguments) => results.get(path.mkString(".") -> arguments.size).orElse(TypeEvidence.libraryResult(path.mkString("."))).getOrElse(BeDataType.AnyType)
    case E.ListOf(items, _) => BeDataType.ListType(common(items))
    case E.ListFilled(_, item, _) => BeDataType.ListType(common(Seq(item)))
    case E.ListTable(_, _, item, _) => BeDataType.ListType(BeDataType.ListType(common(Seq(item))))
    case E.ListOperation(NeutralListOperation.Get, list, _, _, _) => static(list) match {
      case BeDataType.ListType(element) => element
      case _ => BeDataType.AnyType
    }
    case E.ListOperation(NeutralListOperation.Length, _, _, _, _) => BeDataType.Int
    case E.ListOperation(NeutralListOperation.Slice, list, _, _, _) => static(list)
    // A join: `+` with a text joins text.
    case E.Binary(NeutralOperator.Plus, left, right) if static(left) == BeDataType.String || static(right) == BeDataType.String => BeDataType.String
    case _ => BeDataType.AnyType
  }

  /** Whether Snap computes `value` as a whole number: whole literals, `int` variables, the loop `counters` with whole
    * bounds, truncations, and negations, absolute values, sums, differences, products, floor quotients and remainders of
    * whole numbers.
    */
  def isWholeNumber(value: NeutralExpression, counters: Set[String]): Boolean = value match {
    case E.Literal(raw) => raw.trim.toIntOption.isDefined
    case E.Name(name) => counters(key(name)) || variable(name) == BeDataType.Int
    case E.Call(Seq("int"), Seq(_)) => true
    case E.Unary(NeutralOperator.Minus, operand) => isWholeNumber(operand, counters)
    case E.Call(Seq("abs"), Seq(operand)) => isWholeNumber(operand, counters)
    case E.Binary(operator, left, right) if wholeArithmetic(operator) => isWholeNumber(left, counters) && isWholeNumber(right, counters)
    case other => static(other) == BeDataType.Int
  }
}

object SnapValueTypes {
  /** Snap names compare by their parts, as the shared tree's names do (`my size` and `mySize` are one name). */
  def key(name: String): String = BeEntityName.fromCodeString(name.trim).universalInterpretation()

  private val wholeArithmetic: Set[NeutralOperator] = Set(NeutralOperator.Plus, NeutralOperator.Minus, NeutralOperator.Times, NeutralOperator.Fmod,
    NeutralOperator.FloorDivide)

  /** A new list's item type, as [[it.evadid.vm.modules.ListFunctionality.commonType]] gives it: whole-number literals are `int`s. */
  private def common(items: Seq[NeutralExpression]): BeDataType = items.map {
    case E.Literal(raw) if raw.trim.matches("-?[0-9]+") => BeDataType.Int
    case E.Literal(raw) => literal(raw)
    case _ => BeDataType.AnyType
  }.distinct match {
    case Seq(single) => single
    case _ => BeDataType.AnyType
  }
}
