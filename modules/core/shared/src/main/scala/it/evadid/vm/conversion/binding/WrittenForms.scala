package it.evadid.vm.conversion.binding

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.conversion.layer.PatternInfo
import it.evadid.vm.conversion.neutral.NeutralCountingHead
import it.evadid.vm.types.BeDataType

/** The forms a language's writer writes otherwise than a source may, where that depends on types or on what binding
  * knows: binding reports a source written otherwise at its statement ([[ParsedProgramBuilder]]). Each rule lives with
  * its writer's code ([[JavaWrittenForms]], [[PythonWrittenForms]]); a writer that writes these sources as read has
  * [[WrittenForms.none]], and the reports a language's sources never need default to none.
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

  /** The pattern reporting the variable `name` of `dataType`, which a source assigns first without its type, as
    * written with it.
    */
  def variableTyped(name: String, dataType: BeDataType): Option[PatternInfo] = None

  /** The pattern reporting the function `function` as written with the types of its `parameters` and `result`, which
    * the source leaves out and its uses show ([[ParsedTypeInference]]).
    */
  def signatureTyped(function: String, parameters: Seq[(String, BeDataType)], result: Option[BeDataType]): Option[PatternInfo] = None

  /** The pattern reporting the attribute `name` of the class `owner`, which a source assigns without declaring its
    * type, as declared with it.
    */
  def attributeTyped(owner: String, name: String, dataType: BeDataType, isStatic: Boolean): Option[PatternInfo] = None

  /** The pattern reporting the method `method` of the class `owner`, which overrides one of a superclass without the
    * source saying so, as written with that mark.
    */
  def overriding(owner: String, method: String): Option[PatternInfo] = None

  /** The pattern reporting a constructor whose source does not call the superclass's, as written with that call; `runs` is
    * the superclass whose constructor then runs, where it would not without the call.
    */
  def superConstructorCalled(runs: Option[String]): Option[PatternInfo] = None

  /** The pattern reporting the class `name`, which its source calls abstract though no method lacks code, as written
    * without that mark: a class is abstract by its methods alone.
    */
  def abstractWithoutMethods(name: String): Option[PatternInfo] = None
}

private[conversion] object WrittenForms {
  val none: WrittenForms = new WrittenForms {
    override val patterns: Vector[PatternInfo] = Vector.empty

    override def taken(value: BeExpression, wanted: BeDataType): Option[PatternInfo] = None

    override def loop(head: NeutralCountingHead, loop: BeExpression): Option[PatternInfo] = None

    override def division(dividend: BeExpression, divisor: BeExpression): Option[(BeExpression, BeExpression, Option[PatternInfo])] = None
  }
}
