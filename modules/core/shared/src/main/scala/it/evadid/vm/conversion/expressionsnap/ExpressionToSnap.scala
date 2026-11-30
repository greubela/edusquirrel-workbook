package it.evadid.vm.conversion.expressionsnap

import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.ConversionResult.converted
import it.evadid.vm.conversion.snapexpression.SnapExpressionSupport

object ExpressionToSnap {
  /** Snap project XML of `expression`, its header holding the meta information with `dependencies`. */
  def convert(expression: BeExpression, dependencies: Set[BeDependency] = Set.empty): String = {
    converted(SnapExpressionSupport.validateSubset(expression))
    SnapProjectXml.toXml(BeProgram(expression).fullProgram, dependencies = dependencies)
  }
}
