package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.conversion.neutral.{NeutralExpression, NeutralOperator}
import it.evadid.vm.conversion.neutral.NeutralExpression as E

/** How a language writes a call of a shared built-in or library function: the call `path` with `arity` arguments (any
  * arity when none) means `meaning` of its arguments in the neutral layer, unless the program defines `shadowedBy`
  * itself. `meaning` gives none when the arguments do not fit (e.g. `Math.floor` of something other than a division).
  */
final case class IntrinsicSpelling(language: ProgrammingLanguage, path: Seq[String], arity: Option[Int], shadowedBy: Option[String],
    meaning: Seq[NeutralExpression] => Option[NeutralExpression])

/** One theme of intrinsics (operators, math, conversions, lists, …): how each language writes them. Themes are listed in
  * [[IntrinsicSpellings]].
  */
trait IntrinsicTheme {
  def spellings: Seq[IntrinsicSpelling]

  /** Whether the binder reads this theme's calls by name (with aliases, and keeping the written name where the
    * program does not depend on the library), so only the writers use its spellings.
    */
  def readByName: Boolean = false
  def definitions: Seq[(String, it.evadid.vm.code.defining.BeDefineFunction)] = Seq.empty

  /** Operations a language writes as methods of a value of this theme's type, by name and number of arguments. Which
    * values have the type is known only when binding, so the binder reads these.
    */
  def methods: Map[(ProgrammingLanguage, String, Int), BeIntrinsic] = Map.empty

  /** The operation `language` writes as the method `name` with `arity` arguments of this theme's type, if any. */
  final def method(language: ProgrammingLanguage, name: String, arity: Int): Option[BeIntrinsic] = methods.get((language, name, arity))
}

private[intrinsics] object IntrinsicTheme {
  def function(name: String, parameters: Seq[(String, it.evadid.vm.types.BeDataType)],
      output: it.evadid.vm.types.BeDataType, intrinsic: BeIntrinsic): (String, it.evadid.vm.code.defining.BeDefineFunction) = {
    import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable}
    import it.evadid.vm.naming.BeEntityName
    name -> BeDefineFunction(parameters.map((name, kind) => BeDefineVariable(BeEntityName.fromLiteral(name), kind)).toList,
      Some(BeDefineVariable(BeEntityName.fromLiteral("result"), output)), it.evadid.vm.code.abstractions.BeExpression.pass,
      BeDefineFunction.functionInfo(BeEntityName.fromLiteral(name)), Some(intrinsic))
  }
  def binary(operator: NeutralOperator): Seq[NeutralExpression] => Option[NeutralExpression] = {
    case Seq(left, right) => Some(E.Binary(operator, left, right))
    case _ => None
  }

  /** The shared function `name` with the same arguments. */
  def shared(name: String): Seq[NeutralExpression] => Option[NeutralExpression] = shared(Seq(name))

  /** The shared function of the (qualified) `path` with the same arguments. */
  def shared(path: Seq[String]): Seq[NeutralExpression] => Option[NeutralExpression] = arguments => Some(E.Call(path, arguments))
}
