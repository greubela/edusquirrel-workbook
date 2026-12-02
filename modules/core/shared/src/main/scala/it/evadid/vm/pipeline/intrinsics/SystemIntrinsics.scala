package it.evadid.vm.pipeline.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.Java

/** Console output, the shared `print` and `print_to_err`: Java's `System.out.println` and `System.err.println`.
  * Python's `print` is the shared name, and its `print(…, file=sys.stderr)` is a reading pattern. The binder reads
  * console output by name ([[it.evadid.vm.naming.KnownBeEntityNames.resolveSystemMethods]]).
  */
object SystemIntrinsics extends IntrinsicTheme {
  override val readByName: Boolean = true

  /** The classes of the fields Java prints through: `System.out` and `System.err` are `PrintStream`s. */
  val javaFieldClasses: Map[Seq[String], String] = Map(Seq("System", "out") -> "PrintStream", Seq("System", "err") -> "PrintStream")

  override val spellings: Seq[IntrinsicSpelling] = Seq(
    IntrinsicSpelling(Java, Seq("System", "out", "println"), None, None, IntrinsicTheme.shared("print")),
    IntrinsicSpelling(Java, Seq("System", "err", "println"), None, None, IntrinsicTheme.shared("print_to_err")))
}
