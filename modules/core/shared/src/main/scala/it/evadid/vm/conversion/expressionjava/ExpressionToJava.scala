package it.evadid.vm.conversion.expressionjava

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage, Java}
import it.evadid.vm.code.abstractions.BeExpression

object ExpressionToJava {
  /** Java source text of `expression`, its names spelled in `humanLanguage`. */
  def convert(expression: BeExpression, humanLanguage: HumanLanguage = English): String =
    expression.structureInfo.toStringInLanguage(Java, humanLanguage, false)
}
