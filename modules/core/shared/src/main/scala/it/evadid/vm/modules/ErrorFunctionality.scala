package it.evadid.vm.modules

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineVariable, BeFunctionKind, BeFunctionSignature, BeIntrinsic, BeReference}
import it.evadid.vm.code.usage.{BeFunctionCall, BeObjectCreation}
import it.evadid.vm.naming.{BeEntityName, ErrorKind}
import it.evadid.vm.types.BeDataType

/** Errors as objects of built-in classes, one per [[ErrorKind]]: a program makes one with an optional message, throws it
  * ([[it.evadid.vm.code.others.BeThrow]]) and catches it ([[it.evadid.vm.code.controlStructures.BeTry]]), where
  * all it can do with it is read its message or throw it again. Snap and Arduino C have no errors.
  *
  * | Operation | Python | Java |
  * | --- | --- | --- |
  * | [[constructor]] | `ValueError("…")` | `new IllegalArgumentException("…")` |
  * | [[message]] | `str(e)` | `e.getMessage()` |
  */
object ErrorFunctionality {
  /** The built-in class of `kind`. */
  def reference(kind: ErrorKind): BeReference.OfClass = BeReference.OfClass(kind.className)

  /** The kind a value of type `dataType` is, if it is an error. */
  def kindOf(dataType: BeDataType): Option[ErrorKind] = dataType match {
    case BeDataType.ClassType(name) => ErrorKind.named(name)
    case _ => None
  }

  def kindOf(value: BeExpression): Option[ErrorKind] = kindOf(value.staticInformationExpression.staticType)

  private def text(name: String) = BeDefineVariable(BeEntityName.fromLiteral(name), BeDataType.String)

  /** Making an error of `kind`; a call may leave out its message, which is then empty. */
  def constructor(kind: ErrorKind): BeFunctionSignature =
    BeFunctionSignature(BeFunctionKind.Constructor(reference(kind)), List(text("message")), intrinsic = Some(BeIntrinsic.Error))

  /** A new error of `kind` with `message`. */
  def create(kind: ErrorKind, message: BeExpression): BeObjectCreation = BeObjectCreation.of(reference(kind), constructor(kind), Seq(message))

  /** The message of an error, a method of every kind. */
  val message: BeFunctionSignature = BeFunctionSignature(BeFunctionKind.Method(reference(ErrorKind.General), BeEntityName.fromLiteral("message")), Nil,
    Some(text("result")), Some(BeIntrinsic.Error))

  def messageOf(error: BeExpression): BeFunctionCall = BeFunctionCall.on(error, message, Nil)

  /** The kind of error `call` makes, if it makes one. */
  def made(call: BeFunctionCall): Option[ErrorKind] = call.signature.kind match {
    case BeFunctionKind.Constructor(owner) => ErrorKind.named(owner.name)
    case _ => None
  }

  /** The built-in classes, one per kind. */
  lazy val classes: Seq[BeDefineClass] = ErrorKind.values.toSeq.map(kind => BeDefineClass(kind.className, kind.broader.map(reference),
    constructor = Some(constructor(kind).defined()), methods = if kind == ErrorKind.General then List(message.withoutBody) else Nil))
}
