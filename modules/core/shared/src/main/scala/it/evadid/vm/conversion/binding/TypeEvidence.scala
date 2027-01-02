package it.evadid.vm.conversion.binding

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.modules.ListFunctionality
import it.evadid.vm.code.defining.BeFunctionSignature
import it.evadid.vm.code.usage.BeUseValue
import it.evadid.vm.conversion.intrinsics.{CoreLibrary, SharedOperations}
import it.evadid.vm.conversion.neutral.{NeutralOperator, NeutralType}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral}
import it.evadid.vm.types.BeDataType.{BeUnionAllowedTypes, DictType, ListType, SetType}

/** The type rules of the neutral layer, which [[ParsedTypeInference]] and binding share (see `docs/architecture/type-inference.md`):
  * which operators compute numbers and truth values, the type of a literal and of a library function's result, how
  * evidence agrees, a variable's starting value, and how a neutral type is the shared tree's type.
  */
private[conversion] object TypeEvidence {
  private val arithmeticOperators: Set[NeutralOperator] = Set(NeutralOperator.Plus, NeutralOperator.Minus, NeutralOperator.Times,
    NeutralOperator.Divide, NeutralOperator.FloorDivide, NeutralOperator.Remainder, NeutralOperator.Fmod, NeutralOperator.Power)
  private val logicOperators: Set[NeutralOperator] = Set(NeutralOperator.Less, NeutralOperator.LessEqual, NeutralOperator.Greater,
    NeutralOperator.GreaterEqual, NeutralOperator.Equal, NeutralOperator.NotEqual, NeutralOperator.And, NeutralOperator.Or,
    NeutralOperator.Not)

  /** Whether `operator` computes a number from numbers (`+` also joins text). */
  def arithmetic(operator: NeutralOperator): Boolean = arithmeticOperators(operator)

  /** Whether `operator` computes a truth value: comparisons, `and`, `or`, `not`. */
  def logic(operator: NeutralOperator): Boolean = logicOperators(operator)

  def isNumber(parsed: NeutralType): Boolean = parsed == NeutralType.Numeric || parsed == NeutralType.Integer

  /** The type of the literal `raw`; `AnyType` where its form tells none. */
  def literal(raw: String): BeDataType = BeUseValue(BeDataValueLiteral(raw), None).staticInformationExpression.staticType match {
    case BeDataType.Error | BeDataType.Unit => BeDataType.AnyType
    case known => known
  }

  /** The library or built-in function `name`: an intrinsic's spelling first, then the core library's built-ins. */
  def library(name: String): Option[BeFunctionSignature] =
    SharedOperations.named(name).flatMap(_.definition).orElse(CoreLibrary.builtinFunctionsByName.get(name))

  /** The result type of the library or built-in function `name`. */
  def libraryResult(name: String): Option[BeDataType] = library(name).flatMap(_.output).map(_.variableType)

  /** The single type all known evidence agrees on: unknown evidence is ignored, numbers of both kinds widen to
    * `Numeric`, other conflicting evidence agrees on none.
    */
  def agreed(evidence: Seq[Option[NeutralType]]): Option[NeutralType] = evidence.flatten.distinct match {
    case Seq(single) => Some(single)
    case types if types.nonEmpty && types.forall(isNumber) => Some(NeutralType.Numeric)
    case _ => None
  }

  /** The literal of the value a variable of `dataType` starts with before its first assignment, as Snap starts every
    * variable with a value: `False` for `bool`, `""` for `str`, else `0`.
    */
  def defaultLiteral(dataType: BeDataType): String = dataType match {
    case BeDataType.Boolean => "False"
    case BeDataType.String => "\"\""
    case _ => "0"
  }

  /** The value Java and Scala give a new array item of `element` type, where the shared tree has one: none for texts and
    * objects, whose items start as `null`.
    */
  def defaultItem(element: NeutralType): Option[String] =
    if element == NeutralType.Text then None else ListFunctionality.defaultItem(dataType(element))

  /** A declared type of the neutral layer as the shared tree's type, as binding reads it. */
  def dataType(parsed: NeutralType): BeDataType = parsed match {
    case NeutralType.AnyValue => BeDataType.AnyType
    case NeutralType.Integer => BeDataType.Int
    case NeutralType.Numeric => BeDataType.Numeric
    case NeutralType.Boolean => BeDataType.Boolean
    case NeutralType.Text => BeDataType.String
    case NeutralType.Date => BeDataType.Date
    case NeutralType.Unit => BeDataType.Unit
    case NeutralType.Named(name) => BeDataType.ClassType(BeEntityName.fromCodeString(name))
    case NeutralType.Union(options) => BeUnionAllowedTypes(options.map(dataType).toSet)
    case NeutralType.ListOf(element) => ListType(dataType(element))
    case NeutralType.SetOf(element) => SetType(dataType(element))
    case NeutralType.DictOf(key, value) => DictType(dataType(key), dataType(value))
  }

  /** The shared tree's type as the neutral layer declares it; the inverse of [[dataType]], `AnyValue` for types the
    * neutral layer has no form of.
    */
  def neutral(dataType: BeDataType): NeutralType = dataType match {
    case BeDataType.Int => NeutralType.Integer
    case BeDataType.Numeric => NeutralType.Numeric
    case BeDataType.Boolean => NeutralType.Boolean
    case BeDataType.String => NeutralType.Text
    case BeDataType.Date => NeutralType.Date
    case BeDataType.Unit => NeutralType.Unit
    case ListType(element) => NeutralType.ListOf(neutral(element))
    case SetType(element) => NeutralType.SetOf(neutral(element))
    case DictType(key, value) => NeutralType.DictOf(neutral(key), neutral(value))
    case BeDataType.ClassType(name) => NeutralType.Named(name.spelling(AppLanguage.English))
    case BeUnionAllowedTypes(options) => NeutralType.Union(options.toSeq.map(neutral))
    case _ => NeutralType.AnyValue
  }
}
