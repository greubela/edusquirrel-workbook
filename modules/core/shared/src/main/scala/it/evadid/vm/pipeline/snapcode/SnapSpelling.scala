package it.evadid.vm.pipeline.snapcode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable}
import it.evadid.vm.conversion.snapexpression.{SnapControlFlow, SnapExpressionSupport}
import it.evadid.vm.naming.NamingStyle

/** How a Snap project spells the program's own names: variables and blocks in one human language (names of an
  * exercise's dictionary have one spelling per language). Lookups stay keyed by the universal spelling
  * ([[SnapControlFlow.variableName]], [[SnapExpressionSupport.pythonNameOf]]); only what the project shows is spelled.
  */
final case class SnapSpelling(variables: Map[String, String], functions: Map[String, String]) {
  def variable(universal: String): String = variables.getOrElse(universal, universal)
  def function(universal: String): String = functions.getOrElse(universal, universal)
}

object SnapSpelling {
  /** The universal spelling of every name. */
  val universal: SnapSpelling = SnapSpelling(Map.empty, Map.empty)

  /** The spellings of `program`'s own names in `humanLanguage`. */
  def of(program: BeExpression, humanLanguage: HumanLanguage): SnapSpelling = SnapSpelling(
    program.subtree.collect { case variable: BeDefineVariable =>
      SnapControlFlow.variableName(variable) -> variable.name.getNameIn(humanLanguage, NamingStyle.SnakeCase)
    }.toMap,
    program.subtree.collect { case function: BeDefineFunction if function.functionTypeInfo.isNamed.nonEmpty =>
      SnapExpressionSupport.pythonNameOf(function) -> function.functionTypeInfo.displayName.getNameIn(humanLanguage, NamingStyle.SnakeCase).trim
    }.toMap)
}
