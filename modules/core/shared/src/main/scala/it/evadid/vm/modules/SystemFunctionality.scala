package it.evadid.vm.modules

import it.evadid.vm.code.defining.{BeDefineClass, BeDefineVariable, BeFunctionKind, BeFunctionSignature, BeIntrinsic, BeReference}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType

/** Canonical static system functions, independent of Java/Python/Snap surface spelling: a line to the output or the
  * error stream, or the same text without ending the line (`inline`).
  */
object SystemFunctionality {
  /** One console output: its `intrinsic`, the library `method` performing it, whether it writes to the error stream and
    * whether it prints without ending the line (`inline`).
    */
  final case class Output(intrinsic: BeIntrinsic, method: String, toErrorStream: Boolean, inline: Boolean)

  /** The console outputs, the one table the runtime, the binder and the writers read them from. */
  val outputs: Seq[Output] = Seq(Output(BeIntrinsic.Print, "printToOut", toErrorStream = false, inline = false),
    Output(BeIntrinsic.PrintErr, "printToErr", toErrorStream = true, inline = false),
    Output(BeIntrinsic.PrintInline, "printInlineToOut", toErrorStream = false, inline = true),
    Output(BeIntrinsic.PrintInlineErr, "printInlineToErr", toErrorStream = true, inline = true))

  private val byIntrinsic: Map[BeIntrinsic, Output] = outputs.map(output => output.intrinsic -> output).toMap

  /** The console output `intrinsic` is, one of [[intrinsics]]. */
  def output(intrinsic: BeIntrinsic): Output = byIntrinsic(intrinsic)

  /** The console output intrinsics. */
  val intrinsics: Set[BeIntrinsic] = byIntrinsic.keySet

  /** Whether `intrinsic` writes to the error stream. */
  def toErrorStream(intrinsic: BeIntrinsic): Boolean = byIntrinsic.get(intrinsic).exists(_.toErrorStream)

  /** Whether `intrinsic` writes its text without ending the line. */
  def inline(intrinsic: BeIntrinsic): Boolean = byIntrinsic.get(intrinsic).exists(_.inline)

  /** The output writing to the stream of `intrinsic` without ending the line. */
  def inlined(intrinsic: BeIntrinsic): Option[BeIntrinsic] = byIntrinsic.get(intrinsic).flatMap(output =>
    outputs.find(other => other.inline && other.toErrorStream == output.toErrorStream)).map(_.intrinsic)

  /** Whether `function` is console output. */
  def isOutput(function: BeFunctionSignature): Boolean = function.intrinsic.exists(intrinsics)

  /** Whether `call` converts a value to text (`str(value)`). */
  def isToText(call: BeFunctionCall): Boolean = call.signature.intrinsic.contains(BeIntrinsic.ToText)

  /** Whether `call` joins a text with other values (`"a" + value`). */
  def isTextJoin(call: BeFunctionCall): Boolean =
    call.operatorSymbol.contains("+") && call.arguments.exists(_.staticInformationExpression.staticType == BeDataType.String)

  /** Whether `call` shows its arguments as text: printed, converted to text or joined with one. */
  def showsAsText(call: BeFunctionCall): Boolean = isOutput(call.signature) || isToText(call) || isTextJoin(call)

  lazy val library: BeDefineClass = {
    val value = BeDefineVariable(BeEntityName.fromLiteral("value"), BeDataType.AnyType)
    val name = BeEntityName.fromLiteral("SystemFunctionality")
    BeDefineClass(name, methods = outputs.map(output => BeFunctionSignature(
      BeFunctionKind.StaticMethod(BeReference.OfClass(name), BeEntityName.fromLiteral(output.method)), List(value), None, Some(output.intrinsic)).withoutBody).toList)
  }

  def function(intrinsic: BeIntrinsic, arity: Int): BeFunctionSignature =
    library.methods.map(_.signature).find(_.intrinsic.contains(intrinsic)).get.copy(inputs = List.tabulate(arity)(index =>
      BeDefineVariable(BeEntityName.fromLiteral(s"arg$index"), BeDataType.AnyType)))
}
