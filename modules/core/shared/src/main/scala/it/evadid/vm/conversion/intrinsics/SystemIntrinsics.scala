package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, Java, Python, SnapLanguage}
import it.evadid.vm.code.defining.{BeIntrinsic, SharedFunction}
import it.evadid.vm.modules.SystemFunctionality
import it.evadid.vm.naming.BeEntityName

/** Console output ([[it.evadid.vm.modules.SystemFunctionality]]), the shared `print` and `print_to_err`: Java's
  * `System.out.println` and `System.err.println`, Python's `print` and Snap's `say` and `think` bubbles (`bubble`,
  * `doThink`). `print_inline` and `print_inline_to_err` print without ending the line: Java's `System.out.print` and
  * `System.err.print`; Snap has no such block. Arduino C's `Serial.println` and `Serial.print` write to the console. Python's `print(…, file=sys.stderr)` is a reading pattern, its
  * `print(…, end=…)` is read when lowering ([[it.evadid.vm.conversion.pythoncode.PythonToNeutral]]), and the Python
  * writer writes both. The binder reads console output by name ([[named]]), with its aliases in any language; it is a
  * built-in, not a library.
  */
private[vm] object SystemIntrinsics extends NamedIntrinsicTheme {
  /** A console output ([[SystemFunctionality.outputs]]) as conversion names it: its shared name and Java's call. */
  private final case class Spelled(output: SystemFunctionality.Output, shared: String, java: Seq[String], arduino: Option[Seq[String]]) {
    val name: BeEntityName = BeEntityName.fromUniversalNameInParts(shared)

    /** What a program may write to call it, in lower case: its shared name, Java's call (also qualified by `java.lang`),
      * Arduino C's call and the library's method (as Java and as Python spell it).
      */
    def aliases: Seq[String] = {
      val javaPath = java.mkString(".").toLowerCase
      Seq(shared, javaPath, s"java.lang.$javaPath", s"systemfunctionality.${output.method.toLowerCase}",
        s"system_functionality.${output.method.replaceAll("([A-Z])", "_$1").toLowerCase}") ++ arduino.map(_.mkString(".").toLowerCase)
    }
  }

  private val spelled: Seq[Spelled] = {
    val names = Map(BeIntrinsic.Print -> ("print", Seq("System", "out", "println"), Some(Seq("Serial", "println"))),
      BeIntrinsic.PrintErr -> ("print_to_err", Seq("System", "err", "println"), None),
      BeIntrinsic.PrintInline -> ("print_inline", Seq("System", "out", "print"), Some(Seq("Serial", "print"))),
      BeIntrinsic.PrintInlineErr -> ("print_inline_to_err", Seq("System", "err", "print"), None))
    SystemFunctionality.outputs.map(output => names(output.intrinsic) match {
      case (shared, java, arduino) => Spelled(output, shared, java, arduino)
    })
  }

  private val byIntrinsic: Map[BeIntrinsic, Spelled] = spelled.map(output => output.output.intrinsic -> output).toMap

  /** The canonical names, one shared object each. */
  val print: BeEntityName = byIntrinsic(BeIntrinsic.Print).name
  val printToErr: BeEntityName = byIntrinsic(BeIntrinsic.PrintErr).name
  val printInlineToErr: BeEntityName = byIntrinsic(BeIntrinsic.PrintInlineErr).name

  /** The shared name of each console output intrinsic, as the intrinsic table spells it. */
  val sharedName: Map[BeIntrinsic, String] = byIntrinsic.view.mapValues(_.shared).toMap

  /** The canonical name of the console output `intrinsic`. */
  def nameOf(intrinsic: BeIntrinsic): BeEntityName = byIntrinsic(intrinsic).name

  /** The shared name of the output that prints as the output named `shared`, which ends the line, does without ending it. */
  def inlined(shared: String): Option[String] = spelled.find(output => output.shared == shared && !output.output.inline)
    .flatMap(output => SystemFunctionality.inlined(output.output.intrinsic)).map(sharedName)

  /** `println`, which the binder reads as `print` in any language, as Java's and Arduino C's console calls end in it. */
  private val printlnAlias = "println"

  private val byAlias: Map[String, NamedIntrinsic] = spelled.flatMap { output =>
    val named = NamedIntrinsic(output.name, Some(output.output.intrinsic), None)
    output.aliases.map(_ -> named)
  }.toMap + (printlnAlias -> NamedIntrinsic(print, Some(BeIntrinsic.Print), None))

  /** The names console output takes in every language: its shared names and [[printlnAlias]]
    * ([[IntrinsicSpellings.reservedNames]]).
    */
  val names: Set[String] = spelled.map(_.shared).toSet + printlnAlias

  override def named(written: String): Option[NamedIntrinsic] = byAlias.get(written.trim.toLowerCase)

  override val unsupported: Seq[UnsupportedCall] =
    Seq(Seq("System", "out", "printf"), Seq("System", "err", "printf")).map(UnsupportedCall(Java, _))

  override val spellings: Seq[IntrinsicSpelling] =
    spelled.map(output => IntrinsicSpelling(Java, output.java, None, None, IntrinsicTheme.shared(output.output.intrinsic))) ++
      spelled.flatMap(output => output.arduino.map(IntrinsicSpelling(ArduinoC, _, None, None, IntrinsicTheme.shared(output.output.intrinsic)))) ++ Seq(
      // Python's `print` ends the line and goes to the error stream or not by its options.
      IntrinsicSpelling(Python, Seq("print"), None, None,
        IntrinsicTheme.shared(BeIntrinsic.Print).copy(functions = spelled.map(output => SharedFunction.BuiltIn(output.output.intrinsic)).toSet)),
      IntrinsicSpelling(SnapLanguage, Seq("bubble"), None, Some("bubble"), IntrinsicTheme.shared(BeIntrinsic.Print)),
      IntrinsicSpelling(SnapLanguage, Seq("doThink"), None, Some("doThink"), IntrinsicTheme.shared(BeIntrinsic.PrintErr)))
}
