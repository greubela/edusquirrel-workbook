package it.evadid.vm.conversion.arduinocode

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.conversion.binding.WrittenForms
import it.evadid.vm.conversion.cfamily.{CountingLoops, WholeDivision}
import it.evadid.vm.conversion.layer.PatternInfo
import it.evadid.vm.conversion.neutral.NeutralCountingHead
import it.evadid.vm.types.BeDataType

/** The forms Arduino C's writer writes by types, by the rules it shares with Java: counting loops' bounds
  * ([[CountingLoops]]) and true division of whole numbers ([[WholeDivision]]). It writes a widening as its cast, as
  * read, so it reports none.
  */
private[conversion] object ArduinoWrittenForms extends WrittenForms {
  /** Relevant: written back, `i <= 9` reads `i < 10`. */
  val boundRewritten: PatternInfo = PatternInfo("arduino-counting-loop-bound", relevant = true)

  /** Relevant: written back, `(double) n / 2` reads `n / 2.0`. */
  val divisionSpelledOtherwise: PatternInfo = PatternInfo("arduino-whole-division-written-otherwise", relevant = true)

  override val patterns: Vector[PatternInfo] = Vector(boundRewritten, divisionSpelledOtherwise)

  override def taken(value: BeExpression, wanted: BeDataType): Option[PatternInfo] = None

  override def loop(head: NeutralCountingHead, loop: BeExpression): Option[PatternInfo] =
    Option.when(CountingLoops.writtenOtherwise(head, loop))(boundRewritten)

  override def division(dividend: BeExpression, divisor: BeExpression): Option[(BeExpression, BeExpression, Option[PatternInfo])] =
    WholeDivision.operands(dividend, divisor).map((left, right, otherwise) => (left, right, Option.when(otherwise)(divisionSpelledOtherwise)))
}
