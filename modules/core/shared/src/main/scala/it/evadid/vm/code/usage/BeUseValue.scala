package it.evadid.vm.code.usage

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineVariable, BeIntrinsic}
import it.evadid.vm.code.tree.BeExpressionNode
import it.evadid.vm.io.BeExpressionStructureInfo
import it.evadid.vm.static.BeExpressionStaticInformation
import it.evadid.vm.types.*

/* necessary to distinguish between "variable is used in a reading context for assigning" or "variable is used in a reading context as parameter"...
 because the VALUE and VARIABLE might be the same... but the USAGE is not (for comparison reasons)
 also... necessary to get from the definevariable to the usevariable
enables to not implement everything in the value (which would be problematic for comparison reasons - 100 and 100 are the same, 100 at this position as parameter and 100 at that position as var def are not the same
*/

case class BeUseValue(value: BeDataValue, contextIfKnown: Option[BeDefineVariable]) extends BeExpression {

  override lazy val structureInfo: BeExpressionStructureInfo[?] = new BeExpressionStructureInfo[BeUseValue](this) {
    override def withReplacedChildren(newChildren: Map[BeChildRole, BeExpression]): BeUseValue = BeUseValue.this

    override def getChildrenAndExtension(myScope: BeScope): Seq[BeExpressionNode] = Seq.empty
  }

  override lazy val staticInformationExpression: BeExpressionStaticInformation = new BeExpressionStaticInformation {
    override def staticType: BeDataType = value.currentType

    override def staticValue: Option[BeDataValue] = Some(value)

  }

}

object BeUseValue {
  /** The whole number `value` is when it is a whole-number literal, possibly negated (`-1`, as the front ends read it). */
  def wholeNumber(value: BeExpression): Option[Int] = value match {
    case BeUseValue(BeDataValueLiteral(raw), _) => raw.trim.toIntOption
    case call: BeFunctionCall if call.operatorSymbol.contains("-") && call.arguments.size == 1 => wholeNumber(call.arguments.head).map(-_)
    case _ => None
  }

  /** Whether the position `value` is taken for a negative number: a negative literal, or a calculation that starts with a
    * minus (`-n - 1`, `-2 * n`) unless it adds a length (`-n + len(t)`) or adds to a number (`-1 + n`). Whether another
    * one (`i - 1`) gets negative only running the program shows.
    */
  def startsNegative(value: BeExpression): Boolean = wholeNumber(value).fold(value match {
    case call: BeFunctionCall => (call.operatorSymbol, call.arguments) match {
      case (Some("-"), Seq(_)) => true
      case (Some("+"), Seq(left, right)) => !isLength(right) && wholeNumber(left).isEmpty && startsNegative(left)
      case (Some("-" | "*" | "//"), Seq(left, _)) => startsNegative(left)
      case _ => false
    }
    case _ => false
  })(_ < 0)

  private def isLength(value: BeExpression): Boolean = value match {
    case call: BeFunctionCall => call.signature.intrinsic.exists(Set(BeIntrinsic.ListLength, BeIntrinsic.TextLength))
    case _ => false
  }
}
