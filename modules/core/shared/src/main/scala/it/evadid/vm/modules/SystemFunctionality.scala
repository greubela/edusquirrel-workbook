package it.evadid.vm.modules

import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeIntrinsic}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType

/** Canonical static system functions, independent of Java/Python/Snap surface spelling: a line to the output or the
  * error stream, or the same text without ending the line (`inline`).
  */
object SystemFunctionality {
  private val methods: Seq[(String, BeIntrinsic)] = Seq("printToOut" -> BeIntrinsic.Print, "printToErr" -> BeIntrinsic.PrintErr,
    "printInlineToOut" -> BeIntrinsic.PrintInline, "printInlineToErr" -> BeIntrinsic.PrintInlineErr)

  /** The console output intrinsics. */
  val intrinsics: Set[BeIntrinsic] = methods.map(_._2).toSet

  /** Whether `intrinsic` writes to the error stream. */
  def toErrorStream(intrinsic: BeIntrinsic): Boolean = intrinsic == BeIntrinsic.PrintErr || intrinsic == BeIntrinsic.PrintInlineErr

  /** Whether `intrinsic` writes its text without ending the line. */
  def inline(intrinsic: BeIntrinsic): Boolean = intrinsic == BeIntrinsic.PrintInline || intrinsic == BeIntrinsic.PrintInlineErr

  /** Whether `definition` is console output. */
  def isOutput(definition: BeDefineFunction): Boolean = definition.intrinsic.exists(intrinsics)

  lazy val library: BeDefineClass = {
    val value = BeDefineVariable(BeEntityName.fromLiteral("value"), BeDataType.AnyType)
    val signatures = methods.map((name, _) => BeDefineClass.MethodSignature(BeEntityName.fromLiteral(name), List(value), None)).toList
    val definition = BeDefineClass.withMethods(BeEntityName.fromLiteral("SystemFunctionality"), Nil, signatures)
    val byName = methods.toMap
    definition.copy(methods = definition.methods.map(method => method.copy(
      functionTypeInfo = method.functionTypeInfo.copy(funcType = BeDefineFunction.StaticMethod),
      intrinsic = byName.get(method.functionTypeInfo.displayName.universalInterpretation()))))
  }

  def function(intrinsic: BeIntrinsic, arity: Int): BeDefineFunction =
    library.methods.find(_.intrinsic.contains(intrinsic)).get.copy(inputs = List.tabulate(arity)(index =>
      BeDefineVariable(BeEntityName.fromLiteral(s"arg$index"), BeDataType.AnyType)))
}
