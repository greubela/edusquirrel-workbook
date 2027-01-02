package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, Java, Python, Scala, SnapLanguage}
import it.evadid.vm.code.defining.{BeDefineVariable, BeFunctionSignature, BeIntrinsic, SharedFunction}
import it.evadid.vm.execution.behaviour.{Behaviour, WorldStep}
import it.evadid.vm.modules.{ModuleCommand, SystemCommand, SystemFunctionality}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType

/** Console output ([[it.evadid.vm.modules.SystemFunctionality]]), the shared `print` and `print_to_err`, and `print_inline`
  * and `print_inline_to_err`, which print without ending the line. Python writes all four as its `print`, whose
  * `file=sys.stderr` is a reading pattern and whose `end=…` is read when lowering
  * ([[it.evadid.vm.conversion.pythoncode.PythonToNeutral]]). The binder reads console output by name ([[named]]), with its
  * aliases in any language; it is a built-in, not a library.
  */
private[vm] object SystemIntrinsics extends NamedIntrinsicTheme {
  /** A console output ([[SystemFunctionality.outputs]]) as conversion names it: its shared name and the calls it is in
    * Java, Scala, Arduino C and Snap; Scala also has the one in Java.
    */
  private final case class Spelled(intrinsic: BeIntrinsic, shared: String, java: Seq[String], scala: Seq[String], arduino: Option[Seq[String]] = None, snap: Option[String] = None) {
    val output: SystemFunctionality.Output = SystemFunctionality.output(intrinsic)

    val name: BeEntityName = BeEntityName.fromUniversalNameInParts(shared)

    /** What a program may write to call it, in lower case: its shared name, Java's call (also qualified by `java.lang`),
      * Arduino C's call and the library's method (as Java and as Python spell it).
      */
    def aliases: Seq[String] = {
      val javaPath = java.mkString(".").toLowerCase
      Seq(shared, javaPath, s"java.lang.$javaPath", s"systemfunctionality.${output.method.toLowerCase}",
        s"system_functionality.${output.method.replaceAll("([A-Z])", "_$1").toLowerCase}") ++ arduino.map(_.mkString(".").toLowerCase)
    }

    /** Writes its values' text, separated by spaces and, unless it prints inline, ending the line. */
    private val prints: Behaviour = Behaviour.InWorld { call =>
      val message = call.operands.allShown.mkString(" ") + (if output.inline then "" else "\n")
      WorldStep(command = Some(ModuleCommand.System(if output.toErrorStream then SystemCommand.PrintToErr(message) else SystemCommand.PrintToOut(message))))
    }

    def operation: SharedOperation = SharedOperation(SharedFunction.BuiltIn(intrinsic), OperationSignature.Variadic(
      BeFunctionSignature.function(name, List(BeDefineVariable(BeEntityName.fromUniversalNameInParts("value"), BeDataType.AnyType)),
        Some(BeDefineVariable(BeEntityName.fromUniversalNameInParts("result"), BeDataType.Unit)), Some(intrinsic))),
      Map(Java -> IntrinsicTheme.call(java *), Scala -> IntrinsicTheme.call(scala *), Python -> IntrinsicTheme.call("print")) ++
        arduino.map(path => ArduinoC -> IntrinsicTheme.call(path *)) ++ snap.map(selector => SnapLanguage -> IntrinsicTheme.call(selector)), prints)
  }

  private val spelled: Seq[Spelled] = Seq(
    Spelled(BeIntrinsic.Print, "print", Seq("System", "out", "println"), Seq("println"), arduino = Some(Seq("Serial", "println")), snap = Some("bubble")),
    Spelled(BeIntrinsic.PrintErr, "print_to_err", Seq("System", "err", "println"), Seq("System", "err", "println"), snap = Some("doThink")),
    Spelled(BeIntrinsic.PrintInline, "print_inline", Seq("System", "out", "print"), Seq("print"), arduino = Some(Seq("Serial", "print"))),
    Spelled(BeIntrinsic.PrintInlineErr, "print_inline_to_err", Seq("System", "err", "print"), Seq("System", "err", "print")))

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

  /** `println`, which the binder reads as `print` in any language, as Java's and Arduino C's console calls end in it. */
  private val printlnAlias = "println"

  private val byAlias: Map[String, NamedIntrinsic] = spelled.flatMap { output =>
    val named = NamedIntrinsic(output.name, Some(output.intrinsic), None)
    output.aliases.map(_ -> named)
  }.toMap + (printlnAlias -> NamedIntrinsic(print, Some(BeIntrinsic.Print), None))

  /** The names console output takes in every language: its shared names and [[printlnAlias]]
    * ([[SharedOperations.reservedNames]]).
    */
  val names: Set[String] = spelled.map(_.shared).toSet + printlnAlias

  override def named(written: String): Option[NamedIntrinsic] = byAlias.get(written.trim.toLowerCase)

  override val unsupported: Seq[UnsupportedCall] =
    Seq(Seq("System", "out", "printf"), Seq("System", "err", "printf")).map(UnsupportedCall(Java, _))
}
