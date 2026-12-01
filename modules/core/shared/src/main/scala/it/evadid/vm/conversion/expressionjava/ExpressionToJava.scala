package it.evadid.vm.conversion.expressionjava

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.core.datastructures.language.AppLanguage.{English, Java}
import it.evadid.vm.code.abstractions.BeExpression

object ExpressionToJava {
  /** Java source text of `expression`. */
  /** Whole numbers in decimal places print as decimals ([[it.evadid.vm.conversion.printing.DecimalPlaces]]), whichever
    * reader built the expression: Snap's has one kind of number.
    */
  def convert(expression: BeExpression): String =
    it.evadid.vm.conversion.printing.DecimalPlaces.explicit(expression).structureInfo.toStringInLanguage(Java, English, false)
}
