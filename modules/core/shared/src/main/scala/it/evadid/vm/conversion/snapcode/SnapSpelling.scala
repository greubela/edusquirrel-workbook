package it.evadid.vm.conversion.snapcode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeFor
import it.evadid.vm.code.defining.{BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.usage.{BeAssignVariable, BeUseValue}
import it.evadid.vm.types.BeUseValueReference
import it.evadid.vm.conversion.snapexpression.{SnapControlFlow, SnapExpressionSupport}
import it.evadid.vm.naming.NamingStyle

/** How a Snap project spells the program's own names: variables and blocks in one human language (names of an
  * exercise's dictionary have one spelling per language); a variable read from Snap keeps its Snap spelling (`my var`,
  * [[it.evadid.vm.naming.BeEntityName.snapName]]). Lookups stay keyed by the universal spelling
  * ([[SnapControlFlow.variableName]], [[SnapExpressionSupport.pythonNameOf]]); only what the project shows is spelled.
  */
final case class SnapSpelling(variables: Map[String, String], functions: Map[String, String]) {
  def variable(universal: String): String = variables.getOrElse(universal, universal)

  def function(universal: String): String = functions.getOrElse(universal, universal)
}

object SnapSpelling {
  /** The universal spelling of every name. */
  val universal: SnapSpelling = SnapSpelling(Map.empty, Map.empty)

  /** The spellings of `program`'s own names in `humanLanguage`: of every variable it declares, assigns, reads or counts
    * with, and every parameter.
    */
  def of(program: BeExpression, humanLanguage: HumanLanguage): SnapSpelling = SnapSpelling(
    // Copies of a variable without its Snap spelling (e.g. made for a declaration) do not hide it.
    program.subtree.flatMap {
        case variable: BeDefineVariable => Seq(variable)
        case BeAssignVariable(target, _) => Seq(target)
        case BeUseValue(BeUseValueReference(variable), _) => Seq(variable)
        case loop: BeFor => Seq(loop.variable)
        case function: BeDefineFunction => function.inputs
        case _ => Nil
      }.toVector
      .groupBy(SnapControlFlow.variableName).view.mapValues(copies =>
        copies.find(_.name.snapName.nonEmpty).getOrElse(copies.head).name.snapNameIn(humanLanguage)).toMap,
    program.subtree.collect { case function: BeDefineFunction if function.functionTypeInfo.isNamed.nonEmpty =>
      SnapExpressionSupport.pythonNameOf(function) -> function.functionTypeInfo.displayName.getNameIn(humanLanguage, NamingStyle.SnakeCase).trim
    }.toMap)
}
