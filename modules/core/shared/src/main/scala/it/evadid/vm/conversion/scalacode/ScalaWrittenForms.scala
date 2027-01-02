package it.evadid.vm.conversion.scalacode

import it.evadid.core.datastructures.language.AppLanguage.Scala
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.conversion.binding.WrittenForms
import it.evadid.vm.conversion.cfamily.{CountingLoops, WholeDivision}
import it.evadid.vm.conversion.intrinsics.{EmptyCheck, ErrorIntrinsics}
import it.evadid.vm.conversion.layer.{Messages, PatternInfo}
import it.evadid.vm.conversion.neutral.NeutralCountingHead
import it.evadid.vm.types.BeDataType

/** The forms Scala's writer writes by types, by the rules it shares with Java: counting loops' bounds
  * ([[CountingLoops]]), true division of whole numbers ([[WholeDivision]]) and the types a source leaves out. It writes a
  * widening as its conversion, as read, so it reports none.
  */
private[conversion] object ScalaWrittenForms extends WrittenForms {
  /** Relevant: written back, `0 to 9` reads `0 until 10`. */
  val boundRewritten: PatternInfo = PatternInfo("scala-counting-loop-bound", relevant = true)

  /** Relevant: written back, `n.toDouble / 2` reads `n / 2.0`. */
  val divisionSpelledOtherwise: PatternInfo = PatternInfo("scala-whole-division-written-otherwise", relevant = true)

  /** Relevant: written back, `val x = 3` reads `val x: Int = 3`. */
  val typeWritten: PatternInfo = PatternInfo("scala-type-written", relevant = true)

  /** Relevant: written back, a method that overrides one of its superclass has `override`. */
  val overrideWritten: PatternInfo = PatternInfo("scala-override-written", relevant = true)

  override val patterns: Vector[PatternInfo] = Vector(boundRewritten, divisionSpelledOtherwise, typeWritten, overrideWritten,
    EmptyCheck.asComparison(Scala), ErrorIntrinsics.shownByMessage(Scala))

  private def typed(name: String, dataType: BeDataType): PatternInfo = typeWritten.copy(description =
    Messages("ScalaTypeWritten", Messages.code(s"$name: ${dataType.formatTypeForDisplay.getInLanguage(Scala)}")))

  override def variableTyped(name: String, dataType: BeDataType): Option[PatternInfo] = Some(typed(name, dataType))

  override def signatureTyped(function: String, parameters: Seq[(String, BeDataType)], result: Option[BeDataType]): Option[PatternInfo] =
    result.map(typed(s"$function()", _))

  override def attributeTyped(owner: String, name: String, dataType: BeDataType, isStatic: Boolean): Option[PatternInfo] = Some(typed(s"$owner.$name", dataType))

  override def taken(value: BeExpression, wanted: BeDataType): Option[PatternInfo] = None

  override def overriding(owner: String, method: String): Option[PatternInfo] =
    Some(overrideWritten.copy(description = Messages("ScalaOverrideWritten", Messages.code(s"$owner.$method()"))))

  override def loop(head: NeutralCountingHead, loop: BeExpression): Option[PatternInfo] =
    Option.when(CountingLoops.writtenOtherwise(head, loop))(boundRewritten)

  override def division(dividend: BeExpression, divisor: BeExpression): Option[(BeExpression, BeExpression, Option[PatternInfo])] =
    WholeDivision.operands(dividend, divisor).map((left, right, otherwise) => (left, right, Option.when(otherwise)(divisionSpelledOtherwise)))
}
