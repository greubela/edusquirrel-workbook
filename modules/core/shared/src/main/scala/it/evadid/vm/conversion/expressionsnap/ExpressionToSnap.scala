package it.evadid.vm.conversion.expressionsnap

import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.conversion.ConversionResult.converted
import it.evadid.vm.conversion.snapexpression.SnapExpressionSupport

object ExpressionToSnap {
  /** Snap project XML of `expression`, its header holding the meta information ([[SnapProjectXml.metaInformation]]). */
  def convert(expression: BeExpression): String = {
    val snap = withOneKindOfNumber(expression)
    converted(SnapExpressionSupport.validateSubset(snap))
    SnapProjectXml.toXml(BeProgram(snap).fullProgram)
  }

  /** Snap has one kind of number: a whole number made decimal (`float(n)`) is the number itself there. */
  private def withOneKindOfNumber(expression: BeExpression): BeExpression =
    if !expression.subtree.exists(isDecimalOfNumber) then expression
    else BeExpression.rewritten(expression) {
      case call: it.evadid.vm.code.usage.BeFunctionCall if isDecimalOfNumber(call) => withOneKindOfNumber(call.arguments.head)
    }

  private def isDecimalOfNumber(node: BeExpression): Boolean = node match {
    case call: it.evadid.vm.code.usage.BeFunctionCall => call.funcDef.intrinsic.contains(it.evadid.vm.code.defining.BeIntrinsic.ToNumber) &&
      call.arguments.headOption.exists(_.staticInformationExpression.staticType == it.evadid.vm.types.BeDataType.Int)
    case _ => false
  }
}
