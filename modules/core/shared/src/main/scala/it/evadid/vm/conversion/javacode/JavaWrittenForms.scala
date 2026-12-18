package it.evadid.vm.conversion.javacode

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.conversion.binding.WrittenForms
import it.evadid.vm.conversion.layer.PatternInfo
import it.evadid.vm.conversion.neutral.NeutralCountingHead
import it.evadid.vm.types.BeDataType

/** The forms Java's writer writes by types: counting loops' bounds ([[JavaCountingLoops]]), widenings without a cast
  * ([[JavaImplicitWidening]]) and true division of whole numbers ([[JavaWholeDivision]]). Binding also reports the whole
  * divisions Java's lowering reads as Python's ([[JavaWholeDivision.computedAsPython]]), so their pattern is listed here.
  */
private[conversion] object JavaWrittenForms extends WrittenForms {
  override val patterns: Vector[PatternInfo] =
    Vector(JavaCountingLoops.boundRewritten, JavaImplicitWidening.castDropped, JavaWholeDivision.spelledOtherwise,
      JavaWholeDivision.computedAsPython)

  override def taken(value: BeExpression, wanted: BeDataType): Option[PatternInfo] =
    Option.when(JavaImplicitWidening.castLeftOut(value, wanted))(JavaImplicitWidening.castDropped)

  override def loop(head: NeutralCountingHead, loop: BeExpression): Option[PatternInfo] =
    Option.when(JavaCountingLoops.writtenOtherwise(head, loop))(JavaCountingLoops.boundRewritten)

  override def division(dividend: BeExpression, divisor: BeExpression): Option[(BeExpression, BeExpression, Option[PatternInfo])] =
    JavaWholeDivision.operands(dividend, divisor).map((left, right, otherwise) => (left, right, Option.when(otherwise)(JavaWholeDivision.spelledOtherwise)))
}
