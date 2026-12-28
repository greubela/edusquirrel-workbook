package it.evadid.vm.conversion.cfamily

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeRepeatNr}
import it.evadid.vm.code.usage.{BeFunctionCall, BeUseValue}
import it.evadid.vm.conversion.neutral.NeutralCountingHead
import it.evadid.vm.types.BeDataType

/** How Java and Arduino C write a counting loop's head, `for (int i = start; i < limit; i = i + 1)`: its direction
  * ([[down]]) and its bound ([[bound]]). The shared tree counts to an inclusive end, so the two forms of a bound
  * (`i < 10`, `i <= 9`) are written in one ([[writtenExclusive]]), and a head read in the other is written otherwise
  * ([[writtenOtherwise]]), which each language's written forms report.
  */
private[conversion] object CountingLoops {
  /** Whether the loop `bound`, read from a head written as `head`, is written with another head: a counting loop with
    * the other form of bound ([[writtenExclusive]]), a repetition (whose counter its body does not read) other than from
    * 0 below the number of passes by 1.
    */
  def writtenOtherwise(head: NeutralCountingHead, bound: BeExpression): Boolean = bound match {
    case _: BeRepeatNr => !(head.step == 1 && head.fromZero && head.exclusive)
    case loop: BeFor => head.exclusive != writtenExclusive(loop)
    case _ => false
  }

  /** The shape of a loop's last value: a whole number, a whole-number expression `base` with a whole number added
    * (`n - 1` adds -1), or another expression.
    */
  enum EndShape {
    case Whole(value: Int)
    case Offset(base: BeExpression, amount: Int)
    case Other
  }

  def endShape(end: BeExpression): EndShape = (BeUseValue.wholeNumber(end), end) match {
    case (Some(value), _) => EndShape.Whole(value)
    case (_, call: BeFunctionCall) if call.arguments.size == 2 && call.arguments.head.staticInformationExpression.staticType == BeDataType.Int =>
      (call.operatorSymbol, BeUseValue.wholeNumber(call.arguments(1))) match {
        case (Some("+"), Some(amount)) => EndShape.Offset(call.arguments.head, amount)
        case (Some("-"), Some(amount)) => EndShape.Offset(call.arguments.head, -amount)
        case _ => EndShape.Other
      }
    case _ => EndShape.Other
  }

  /** Whether `loop` is written counting down: Snap's two-way `for` can only be decided for whole-number bounds; with
    * computed bounds it counts up.
    */
  def down(loop: BeFor): Boolean = loop.direction match {
    case BeFor.Direction.Up => false
    case BeFor.Direction.Down => true
    case BeFor.Direction.Either => BeUseValue.wholeNumber(loop.start).zip(BeUseValue.wholeNumber(loop.end)).exists(_ > _)
  }

  /** The bound one `step` past the last value `end`, written by `write`, where a loop is written with it
    * ([[writtenExclusive]]): after a whole number, or after a whole-number expression with a whole number added (`n - 1`
    * past by 1 is `n`). 
    */
  def boundPast(end: BeExpression, step: Int, write: BeExpression => String): String = endShape(end) match {
    case EndShape.Whole(value) => (value + step).toString
    case EndShape.Offset(base, amount) =>
      val written = write(base).replaceAll("\n", "").trim
      val past = amount + step
      if past == 0 then written else if past > 0 then s"$written + $past" else s"$written - ${-past}"
    case EndShape.Other => write(end)
  }

  /** Whether `loop` is written with the bound one step past its last value (`i < stop`, `i > stop` down) rather than
    * with the last value (`i <= end`, `i >= end`). As C-family code usually counts: up from 0 below a whole number (`i < 10`), and
    * below or above an expression that then adds less (`i < n` for the last value n - 1, `i > n` down for n + 1);
    * otherwise to the last value (`i <= 10` from 1, `i <= n`, `i >= 0`). A decimal counter is always written to its
    * last value, as the two forms differ for it.
    */
  def writtenExclusive(loop: BeFor): Boolean = loop.variable.variableType == BeDataType.Int && (endShape(loop.end) match {
    case EndShape.Whole(_) => !down(loop) && BeUseValue.wholeNumber(loop.start).contains(0)
    case EndShape.Offset(_, amount) => if down(loop) then amount > 0 else amount < 0
    case EndShape.Other => false
  })

  /** The bound of `loop`'s head as Java and Arduino C write it, the comparison included (`< 10`, `>= n`), values
    * written by `write`.
    */
  def bound(loop: BeFor, write: BeExpression => String): String = {
    val downwards = down(loop)
    if writtenExclusive(loop) then s"${if downwards then ">" else "<"} ${boundPast(loop.end, if downwards then -1 else 1, write)}"
    else s"${if downwards then ">=" else "<="} ${write(loop.end)}"
  }
}
