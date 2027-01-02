package it.evadid.vm.conversion.pythoncode

import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.conversion.binding.WrittenForms
import it.evadid.vm.conversion.intrinsics.ListIntrinsics
import it.evadid.vm.conversion.layer.{Messages, PatternInfo}
import it.evadid.vm.conversion.neutral.NeutralCountingHead
import it.evadid.vm.types.BeDataType

/** The forms Python's writer writes otherwise than a Python source may, by the types binding knows: it writes every
  * type (a variable's where it is first assigned, a function's parameters and result, a class's attributes) and a literal
  * negative position with the length. Binding
  * reports each at the source it changes, so normalizing and converting say what they add.
  */
private[conversion] object PythonWrittenForms extends WrittenForms {
  val variableTypeWritten: PatternInfo = PatternInfo("python-variable-type-written", relevant = true)

  val signatureTypesWritten: PatternInfo = PatternInfo("python-signature-types-written", relevant = true)

  val attributeTypeWritten: PatternInfo = PatternInfo("python-attribute-type-written", relevant = true)

  /** Relevant: written back, a constructor of a subclass has `super().__init__()` first, which Python does not call silently. */
  val superConstructorWritten: PatternInfo = PatternInfo("python-super-constructor-written", relevant = true)

  /** Relevant: written back, a class without abstract methods has no `ABC`. */
  val abstractLeftOut: PatternInfo = PatternInfo("python-abstract-without-methods-left-out", relevant = true)

  override val patterns: Vector[PatternInfo] = Vector(variableTypeWritten, signatureTypesWritten, attributeTypeWritten, superConstructorWritten, abstractLeftOut,
    ListIntrinsics.positionWrittenWithLength)

  override def taken(value: BeExpression, wanted: BeDataType): Option[PatternInfo] = None

  override def loop(head: NeutralCountingHead, loop: BeExpression): Option[PatternInfo] = None

  override def division(dividend: BeExpression, divisor: BeExpression): Option[(BeExpression, BeExpression, Option[PatternInfo])] = None

  override def variableTyped(name: String, dataType: BeDataType): Option[PatternInfo] = typeName(dataType).map { spelled =>
    variableTypeWritten.copy(description = Messages("PythonVariableTypeWritten", Messages.code(name), Messages.code(s"$name: $spelled")))
  }

  override def signatureTyped(function: String, parameters: Seq[(String, BeDataType)], result: Option[BeDataType]): Option[PatternInfo] = {
    val typed = parameters.flatMap((name, dataType) => typeName(dataType).map(spelled => s"$name: $spelled")) ++
      result.flatMap(typeName).map(spelled => s"-> $spelled")
    Option.when(typed.nonEmpty)(signatureTypesWritten.copy(description =
      Messages("PythonSignatureTypesWritten", Messages.code(s"def $function"), Messages.code(typed.mkString(", ")))))
  }

  override def attributeTyped(owner: String, name: String, dataType: BeDataType, isStatic: Boolean): Option[PatternInfo] =
    typeName(dataType).map(spelled => if isStatic then s"ClassVar[$spelled]" else spelled).map { spelled =>
      attributeTypeWritten.copy(description =
        Messages("PythonAttributeTypeWritten", Messages.code(name), Messages.code(owner), Messages.code(s"$name: $spelled")))
    }

  override def abstractWithoutMethods(name: String): Option[PatternInfo] =
    Some(abstractLeftOut.copy(description = Messages("AbstractLeftOut", Messages.code(name), Messages.code("ABC"))))

  override def superConstructorCalled(runs: Option[String]): Option[PatternInfo] = {
    // An argument, since a template reads each `_` as a place for one.
    val call = Messages.code("super().__init__()")
    Some(superConstructorWritten.copy(description = runs.fold(Messages("SuperConstructorWritten", call))(superclass =>
      Messages("SuperConstructorRuns", call, Messages.code(superclass)))))
  }

  private val names = PythonNames(English)

  /** `dataType` as Python's annotations spell it (a value of any type as `Any`). */
  private def typeName(dataType: BeDataType): Option[String] = Some(names.typeName(dataType))
}
