package it.evadid.vm.conversion.expressionsnap

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}

import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.conversion.ConversionResult.converted
import it.evadid.vm.conversion.snapexpression.SnapExpressionSupport

object ExpressionToSnap {
  /** Snap project XML of `expression`. */
  def convert(expression: BeExpression): String = {
    converted(SnapExpressionSupport.validateSubset(expression))
    SnapProjectXml.toXml(BeProgram(it.evadid.vm.conversion.snapexpression.SnapStaticMembers.flattened(expression)).fullProgram)
  }
}
