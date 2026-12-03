package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.Java

/** Console output, the shared `print` and `print_to_err`: Java's `System.out.println` and `System.err.println`.
  * Python's `print` is the shared name, and its `print(…, file=sys.stderr)` is a reading pattern. The binder reads
  * console output by name ([[it.evadid.vm.naming.KnownBeEntityNames.resolveSystemMethods]]).
  */
private[vm] object SystemIntrinsics extends IntrinsicTheme {
  override val readByName: Boolean = true


  override val spellings: Seq[IntrinsicSpelling] = Seq(
    IntrinsicSpelling(Java, Seq("System", "out", "println"), None, None, IntrinsicTheme.shared("print")),
    IntrinsicSpelling(Java, Seq("System", "err", "println"), None, None, IntrinsicTheme.shared("print_to_err")))
}
