package it.evadid.vm.conversion.binding

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.conversion.javacode.JavaWrittenForms
import it.evadid.vm.conversion.layer.PatternInfo
import it.evadid.vm.conversion.neutral.NeutralCountingHead
import it.evadid.vm.types.BeDataType

/** The forms a language's writer writes otherwise than a source may, where that depends on types: binding knows them and
  * reports a source written otherwise at its statement ([[ParsedProgramBuilder]]). Each rule lives with its writer's code
  * ([[JavaWrittenForms]]); a writer that writes these sources as read has [[WrittenForms.none]].
  */
private[conversion] trait WrittenForms {
  /** The patterns these reports name. */
  def patterns: Vector[PatternInfo]

  /** The pattern reporting `value`, where a `wanted` value is taken, as written otherwise. */
  def taken(value: BeExpression, wanted: BeDataType): Option[PatternInfo]

  /** The pattern reporting the counting loop `loop`, read with `head`, as written otherwise. */
  def loop(head: NeutralCountingHead, loop: BeExpression): Option[PatternInfo]

  /** The operands the division of `dividend` by `divisor` divides, where the source spells them otherwise for the
    * language's sake, and the pattern reporting it as written otherwise, if it is.
    */
  def division(dividend: BeExpression, divisor: BeExpression): Option[(BeExpression, BeExpression, Option[PatternInfo])]
}

private[conversion] object WrittenForms {
  val none: WrittenForms = new WrittenForms {
    override val patterns: Vector[PatternInfo] = Vector.empty

    override def taken(value: BeExpression, wanted: BeDataType): Option[PatternInfo] = None

    override def loop(head: NeutralCountingHead, loop: BeExpression): Option[PatternInfo] = None

    override def division(dividend: BeExpression, divisor: BeExpression): Option[(BeExpression, BeExpression, Option[PatternInfo])] = None
  }

  def of(language: ProgrammingLanguage): WrittenForms = if language == Java then JavaWrittenForms else none
}
