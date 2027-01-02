package it.evadid.vm.conversion.javacode

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.conversion.binding.WrittenForms
import it.evadid.vm.conversion.cfamily.{CountingLoops, WholeDivision}
import it.evadid.vm.conversion.intrinsics.{EmptyCheck, ErrorIntrinsics}
import it.evadid.vm.conversion.layer.{Messages, PatternInfo}
import it.evadid.vm.conversion.neutral.NeutralCountingHead
import it.evadid.vm.types.BeDataType

/** The forms Java's writer writes by types: counting loops' bounds ([[CountingLoops]]), widenings without a cast
  * ([[JavaImplicitWidening]]) and true division of whole numbers ([[WholeDivision]]).
  */
private[conversion] object JavaWrittenForms extends WrittenForms {
  /** Relevant: written back, `i <= 9` reads `i < 10`. */
  val boundRewritten: PatternInfo = PatternInfo("java-counting-loop-bound", relevant = true)

  /** Relevant: written back, `(double) n / 2` reads `n / 2.0`. */
  val divisionSpelledOtherwise: PatternInfo = PatternInfo("java-whole-division-written-otherwise", relevant = true)

  /** Relevant: written back, a method that overrides one of its superclass has `@Override`. */
  val overrideWritten: PatternInfo = PatternInfo("java-override-written", relevant = true)

  /** Relevant: written back, a constructor of a subclass has the `super();` Java calls silently. */
  val superConstructorWritten: PatternInfo = PatternInfo("java-super-constructor-written", relevant = true)

  /** Relevant: written back, a class without abstract methods has no `abstract`. */
  val abstractLeftOut: PatternInfo = PatternInfo("java-abstract-without-methods-left-out", relevant = true)

  override val patterns: Vector[PatternInfo] = Vector(boundRewritten, JavaImplicitWidening.castDropped, divisionSpelledOtherwise,
    EmptyCheck.asComparison, overrideWritten, superConstructorWritten, abstractLeftOut, ErrorIntrinsics.shownByMessage)

  override def taken(value: BeExpression, wanted: BeDataType): Option[PatternInfo] =
    Option.when(JavaImplicitWidening.castLeftOut(value, wanted))(JavaImplicitWidening.castDropped)

  override def overriding(owner: String, method: String): Option[PatternInfo] =
    Some(overrideWritten.copy(description = Messages("JavaOverrideWritten", Messages.code(s"$owner.$method()"))))

  override def abstractWithoutMethods(name: String): Option[PatternInfo] =
    Some(abstractLeftOut.copy(description = Messages("AbstractLeftOut", Messages.code(name), Messages.code("abstract"))))

  override def superConstructorCalled(runs: Option[String]): Option[PatternInfo] =
    Some(superConstructorWritten.copy(description = Messages("SuperConstructorWritten", Messages.code("super();"))))

  override def loop(head: NeutralCountingHead, loop: BeExpression): Option[PatternInfo] =
    Option.when(CountingLoops.writtenOtherwise(head, loop))(boundRewritten)

  override def division(dividend: BeExpression, divisor: BeExpression): Option[(BeExpression, BeExpression, Option[PatternInfo])] =
    WholeDivision.operands(dividend, divisor).map((left, right, otherwise) => (left, right, Option.when(otherwise)(divisionSpelledOtherwise)))
}
