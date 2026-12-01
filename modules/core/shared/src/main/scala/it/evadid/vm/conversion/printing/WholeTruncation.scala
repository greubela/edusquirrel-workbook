package it.evadid.vm.conversion.printing

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.types.BeDataType

/** A truncated quotient or remainder of whole numbers: `int(a / b)` and `int(math.fmod(a, b))`, Java's `int` division
  * `a / b` and remainder `a % b`. The Java reader writes them so; printers of languages with such operators write them
  * back as those, and Snap, with one kind of number, writes a whole remainder as the remainder itself.
  */
final case class WholeTruncation(operator: WholeTruncation.Operator, dividend: BeExpression, divisor: BeExpression)

object WholeTruncation {
  enum Operator { case Quotient, Remainder }

  def of(value: BeExpression): Option[WholeTruncation] = value match {
    case call: BeFunctionCall if call.funcDef.intrinsic.contains(BeIntrinsic.ToInteger) => call.arguments match {
      case List(inner: BeFunctionCall) if inner.isOperator && inner.arguments.size == 2 &&
          inner.arguments.forall(_.staticInformationExpression.staticType == BeDataType.Int) =>
        (inner.funcDef.functionTypeInfo.displayName.universalInterpretation() match {
          case "/" => Some(Operator.Quotient)
          case "fmod" => Some(Operator.Remainder)
          case _ => None
        }).map(WholeTruncation(_, inner.arguments.head, inner.arguments(1)))
      case _ => None
    }
    case _ => None
  }
}
