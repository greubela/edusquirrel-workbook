package it.evadid.vm.pipeline.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.pipeline.neutral.{NeutralExpression, NeutralOperator}
import it.evadid.vm.pipeline.neutral.NeutralExpression as E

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

  /** Operations a language writes as methods of a value of this theme's type, by name and number of arguments. Which
    * values have the type is known only when binding, so the binder reads these.
    */
  def methods: Map[(ProgrammingLanguage, String, Int), BeIntrinsic] = Map.empty
}

private[intrinsics] object IntrinsicTheme {
  def binary(operator: NeutralOperator): Seq[NeutralExpression] => Option[NeutralExpression] = {
    case Seq(left, right) => Some(E.Binary(operator, left, right))
    case _ => None
  }

  /** The shared function `name` with the same arguments. */
  def shared(name: String): Seq[NeutralExpression] => Option[NeutralExpression] = arguments => Some(E.Call(Seq(name), arguments))
}
