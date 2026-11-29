package it.evadid.vm.conversion.expressionjava

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.core.datastructures.language.AppLanguage.{English, Java}
import it.evadid.vm.code.abstractions.BeExpression

object ExpressionToJava {
  /** Java source text of `expression`. */
  def convert(expression: BeExpression): String = expression.structureInfo.toStringInLanguage(Java, English, false)
}
