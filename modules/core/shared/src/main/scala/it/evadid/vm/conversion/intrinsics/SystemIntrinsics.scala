package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, Java, Python, SnapLanguage}
import it.evadid.vm.code.defining.{BeDefineVariable, BeFunctionSignature, BeIntrinsic, SharedFunction}
import it.evadid.vm.execution.behaviour.{Behaviour, WorldStep}
import it.evadid.vm.modules.{ModuleCommand, SystemCommand, SystemFunctionality}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType

/** Console output ([[it.evadid.vm.modules.SystemFunctionality]]), the shared `print` and `print_to_err`, and `print_inline`
  * and `print_inline_to_err`, which print without ending the line. Python writes all four as its `print`, whose
  * `file=sys.stderr` is a reading pattern and whose `end=…` is read when lowering
  * ([[it.evadid.vm.conversion.pythoncode.PythonToNeutral]]). Java also reads its calls qualified by `java.lang`.
  * Console output is a built-in, not a library.
  */
private[vm] object SystemIntrinsics extends IntrinsicTheme {
  import IntrinsicTheme.reading

  /** A console output ([[SystemFunctionality.outputs]]) as conversion names it: its shared name and the calls it is in
    * Java, Arduino C and Snap.
    */
  private final case class Spelled(intrinsic: BeIntrinsic, shared: String, java: Seq[String], arduino: Option[Seq[String]] = None, snap: Option[String] = None) {
    val output: SystemFunctionality.Output = SystemFunctionality.output(intrinsic)

    val name: BeEntityName = BeEntityName.fromUniversalNameInParts(shared)

    /** Writes its values' text, separated by spaces and, unless it prints inline, ending the line. */
    private val prints: Behaviour = Behaviour.InWorld { call =>
      val message = call.operands.allShown.mkString(" ") + (if output.inline then "" else "\n")
      WorldStep(command = Some(ModuleCommand.System(if output.toErrorStream then SystemCommand.PrintToErr(message) else SystemCommand.PrintToOut(message))))
    }

    def operation: SharedOperation = SharedOperation(SharedFunction.BuiltIn(intrinsic), OperationSignature.Variadic(
      BeFunctionSignature.function(name, List(BeDefineVariable(BeEntityName.fromUniversalNameInParts("value"), BeDataType.AnyType)),
        Some(BeDefineVariable(BeEntityName.fromUniversalNameInParts("result"), BeDataType.Unit)), Some(intrinsic))),
      Map(Java -> IntrinsicTheme.call(java *).reading(SourceForm.Call(Seq("java", "lang") ++ java)), Python -> IntrinsicTheme.call("print")) ++
        arduino.map(path => ArduinoC -> IntrinsicTheme.call(path *)) ++ snap.map(selector => SnapLanguage -> IntrinsicTheme.call(selector)), prints)
  }

  private val spelled: Seq[Spelled] = Seq(
    Spelled(BeIntrinsic.Print, "print", Seq("System", "out", "println"), arduino = Some(Seq("Serial", "println")), snap = Some("bubble")),
    Spelled(BeIntrinsic.PrintErr, "print_to_err", Seq("System", "err", "println"), snap = Some("doThink")),
    Spelled(BeIntrinsic.PrintInline, "print_inline", Seq("System", "out", "print"), arduino = Some(Seq("Serial", "print"))),
    Spelled(BeIntrinsic.PrintInlineErr, "print_inline_to_err", Seq("System", "err", "print")))

  override val operations: Seq[SharedOperation] = spelled.map(_.operation)

  private val byIntrinsic: Map[BeIntrinsic, Spelled] = spelled.map(output => output.intrinsic -> output).toMap

  /** The canonical names, one shared object each. */
  val print: BeEntityName = byIntrinsic(BeIntrinsic.Print).name
  val printToErr: BeEntityName = byIntrinsic(BeIntrinsic.PrintErr).name
  val printInlineToErr: BeEntityName = byIntrinsic(BeIntrinsic.PrintInlineErr).name

  /** The shared name of each console output intrinsic. */
  val sharedName: Map[BeIntrinsic, String] = byIntrinsic.view.mapValues(_.shared).toMap

  /** The shared name of the output that prints as the output named `shared`, which ends the line, does without ending it. */
  def inlined(shared: String): Option[String] = spelled.find(output => output.shared == shared && !output.output.inline)
    .flatMap(output => SystemFunctionality.inlined(output.intrinsic)).map(sharedName)

  /** The shared names of console output, which calls have in every language ([[SharedOperations.reservedNames]]). */
  val names: Set[String] = spelled.map(_.shared).toSet

  override val unsupported: Seq[UnsupportedCall] =
    Seq(Seq("System", "out", "printf"), Seq("System", "err", "printf")).map(UnsupportedCall(Java, _))
}
