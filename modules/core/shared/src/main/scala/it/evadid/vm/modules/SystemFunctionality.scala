package it.evadid.vm.modules

import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeIntrinsic}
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

  /** The console output intrinsics. */
  val intrinsics: Set[BeIntrinsic] = byIntrinsic.keySet

  /** Whether `intrinsic` writes to the error stream. */
  def toErrorStream(intrinsic: BeIntrinsic): Boolean = byIntrinsic.get(intrinsic).exists(_.toErrorStream)

  /** Whether `intrinsic` writes its text without ending the line. */
  def inline(intrinsic: BeIntrinsic): Boolean = byIntrinsic.get(intrinsic).exists(_.inline)

  /** The output writing to the stream of `intrinsic` without ending the line. */
  def inlined(intrinsic: BeIntrinsic): Option[BeIntrinsic] = byIntrinsic.get(intrinsic).flatMap(output =>
    outputs.find(other => other.inline && other.toErrorStream == output.toErrorStream)).map(_.intrinsic)

  /** Whether `definition` is console output. */
  def isOutput(definition: BeDefineFunction): Boolean = definition.intrinsic.exists(intrinsics)

  lazy val library: BeDefineClass = {
    val value = BeDefineVariable(BeEntityName.fromLiteral("value"), BeDataType.AnyType)
    val signatures = outputs.map(output => BeDefineClass.MethodSignature(BeEntityName.fromLiteral(output.method), List(value), None)).toList
    val definition = BeDefineClass.withMethods(BeEntityName.fromLiteral("SystemFunctionality"), Nil, signatures)
    val byName = outputs.map(output => output.method -> output.intrinsic).toMap
    definition.copy(methods = definition.methods.map(method => method.copy(
      functionTypeInfo = method.functionTypeInfo.copy(funcType = BeDefineFunction.StaticMethod),
      intrinsic = byName.get(method.functionTypeInfo.displayName.universalInterpretation()))))
  }

  def function(intrinsic: BeIntrinsic, arity: Int): BeDefineFunction =
    library.methods.find(_.intrinsic.contains(intrinsic)).get.copy(inputs = List.tabulate(arity)(index =>
      BeDefineVariable(BeEntityName.fromLiteral(s"arg$index"), BeDataType.AnyType)))
}
