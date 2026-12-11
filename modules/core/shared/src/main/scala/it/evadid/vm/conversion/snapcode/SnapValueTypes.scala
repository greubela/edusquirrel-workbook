package it.evadid.vm.conversion.snapcode

import it.evadid.vm.code.usage.BeUseValue
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.intrinsics.{CoreLibrary, IntrinsicSpellings}
import it.evadid.vm.conversion.neutral.{NeutralExpression, NeutralListOperation, NeutralOperator, NeutralType}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral}

/** How Snap types values, read on the neutral layer. Snap's variables have no types: a value has the type its form
  * makes evident (Snap's arithmetic always reports a number, its comparisons a truth value) or the type of the variable
  * or block it reads, as `variables` (by [[SnapValueTypes.key]]) and `results` (by block name and number of inputs,
  * which tells overloads apart) know them.
  */
final case class SnapValueTypes(variables: Map[String, BeDataType], results: Map[(String, Int), BeDataType]) {
  import SnapValueTypes.*

  /** These types with the variables `typed` (by Snap name) added, hiding variables of their names. */
  def withVariables(typed: Iterable[(String, BeDataType)]): SnapValueTypes =
    copy(variables = variables ++ typed.map((name, dataType) => key(name) -> dataType))

  def variable(name: String): BeDataType = variables.getOrElse(key(name), BeDataType.AnyType)

  /** The type a value's form or what it reads gives it; Snap's operators are untyped here. */
  def static(value: NeutralExpression): BeDataType = value match {
    case E.Literal(raw) => literal(raw)
    case E.Name(name) => variable(name)
    case E.Call(path, arguments) => results.get(path.mkString(".") -> arguments.size).orElse(library(path.mkString("."))).getOrElse(BeDataType.AnyType)
    case E.ListOf(items, _) => BeDataType.ListType(common(items))
    case E.ListFilled(_, item, _) => BeDataType.ListType(common(Seq(item)))
    case E.ListOperation(NeutralListOperation.Get, list, _, _) => static(list) match {
      case BeDataType.ListType(element) => element
      case _ => BeDataType.AnyType
    }
    case E.ListOperation(NeutralListOperation.Length, _, _, _) => BeDataType.Int
    case E.ListOperation(NeutralListOperation.Slice, list, _, _) => static(list)
    // A join: `+` with a text joins text.
    case E.Binary(NeutralOperator.Plus, left, right) if static(left) == BeDataType.String || static(right) == BeDataType.String => BeDataType.String
    case _ => BeDataType.AnyType
  }

  /** The type of a reported value: Snap's arithmetic reports a number, its comparisons and logic a truth value. */
  def reported(value: NeutralExpression): BeDataType = value match {
    case E.Binary(operator, _, _) if arithmetic(operator) => BeDataType.Numeric
    case E.Binary(operator, _, _) if logic(operator) => BeDataType.Boolean
    case E.Unary(NeutralOperator.Not, _) => BeDataType.Boolean
    case E.Unary(NeutralOperator.Minus, _) => BeDataType.Numeric
    case other => static(other)
  }

  /** The type an assigned value gives a variable: arithmetic on numbers is a number, whatever the operator. */
  def assigned(value: NeutralExpression): BeDataType = value match {
    case E.Binary(operator, left, right) if arithmetic(operator) && Seq(left, right).forall(side => numbers(assigned(side))) =>
      BeDataType.Numeric
    case other => static(other)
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

  val numbers: Set[BeDataType] = Set(BeDataType.Int, BeDataType.Numeric)

  private val arithmeticOperators: Set[NeutralOperator] = Set(NeutralOperator.Plus, NeutralOperator.Minus, NeutralOperator.Times,
    NeutralOperator.Divide, NeutralOperator.FloorDivide, NeutralOperator.Remainder, NeutralOperator.Fmod,
    NeutralOperator.Power)
  private val logicOperators: Set[NeutralOperator] = Set(NeutralOperator.Less, NeutralOperator.LessEqual, NeutralOperator.Greater,
    NeutralOperator.GreaterEqual, NeutralOperator.Equal, NeutralOperator.NotEqual, NeutralOperator.And, NeutralOperator.Or)
  private val wholeArithmetic: Set[NeutralOperator] = Set(NeutralOperator.Plus, NeutralOperator.Minus, NeutralOperator.Times, NeutralOperator.Fmod,
    NeutralOperator.FloorDivide)

  def arithmetic(operator: NeutralOperator): Boolean = arithmeticOperators(operator)
  def logic(operator: NeutralOperator): Boolean = logicOperators(operator)

  def literal(raw: String): BeDataType = BeUseValue(BeDataValueLiteral(raw), None).staticInformationExpression.staticType match {
    case BeDataType.Error | BeDataType.Unit => BeDataType.AnyType
    case known => known
  }

  /** The result type of a library or built-in function. */
  private def library(name: String): Option[BeDataType] =
    IntrinsicSpellings.named(name).flatMap(_.definition).orElse(CoreLibrary.builtinFunctionsByName.get(name)).flatMap(_.outputs).map(_.variableType)

  /** A new list's item type, as [[it.evadid.vm.modules.ListFunctionality.commonType]] gives it: whole-number literals are `int`s. */
  private def common(items: Seq[NeutralExpression]): BeDataType = items.map {
    case E.Literal(raw) if raw.trim.matches("-?[0-9]+") => BeDataType.Int
    case E.Literal(raw) => literal(raw)
    case _ => BeDataType.AnyType
  }.distinct match {
    case Seq(single) => single
    case _ => BeDataType.AnyType
  }

  /** A declared type of the neutral layer, as the binder reads it. */
  def dataType(declared: NeutralType): BeDataType = declared match {
    case NeutralType.AnyValue => BeDataType.AnyType
    case NeutralType.Integer => BeDataType.Int
    case NeutralType.Numeric => BeDataType.Numeric
    case NeutralType.Boolean => BeDataType.Boolean
    case NeutralType.Text => BeDataType.String
    case NeutralType.Date => BeDataType.Date
    case NeutralType.Unit => BeDataType.Unit
    case NeutralType.Named(name) => BeDataType.ClassType(BeEntityName.fromCodeString(name))
    case NeutralType.Union(options) => BeDataType.BeUnionAllowedTypes(options.map(dataType).toSet)
    case NeutralType.ListOf(element) => BeDataType.ListType(dataType(element))
    case NeutralType.SetOf(element) => BeDataType.SetType(dataType(element))
    case NeutralType.DictOf(key, value) => BeDataType.DictType(dataType(key), dataType(value))
  }

  /** A type as the neutral layer declares it. */
  def neutral(dataType: BeDataType): NeutralType = dataType match {
    case BeDataType.Int => NeutralType.Integer
    case BeDataType.Numeric => NeutralType.Numeric
    case BeDataType.Boolean => NeutralType.Boolean
    case BeDataType.String => NeutralType.Text
    case BeDataType.Date => NeutralType.Date
    case BeDataType.Unit => NeutralType.Unit
    case BeDataType.ListType(element) => NeutralType.ListOf(neutral(element))
    case BeDataType.ClassType(name) => NeutralType.Named(name.spelling(it.evadid.core.datastructures.language.AppLanguage.English))
    case BeDataType.BeUnionAllowedTypes(options) => NeutralType.Union(options.toSeq.map(neutral))
    case _ => NeutralType.AnyValue
  }
}
