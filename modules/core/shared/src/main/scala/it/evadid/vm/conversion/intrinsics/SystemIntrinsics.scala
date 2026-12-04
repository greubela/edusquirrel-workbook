package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.naming.BeEntityName

/** Console output ([[it.evadid.vm.modules.SystemFunctionality]]), the shared `print` and `print_to_err`: Java's
  * `System.out.println` and `System.err.println`, Python's `print` and Snap's `say` and `think` bubbles (`bubble`,
  * `doThink`). `print_inline` and `print_inline_to_err` print without ending the line: Java's `System.out.print` and
  * `System.err.print`; Snap has no such block. Python's `print(…, file=sys.stderr)` is a reading pattern, its
  * `print(…, end=…)` is read when lowering ([[it.evadid.vm.conversion.pythoncode.PythonToNeutral]]), and the Python
  * writer writes both. The binder reads console output by name ([[named]]), with its aliases in any language; it is a
  * built-in, not a library.
  */
private[vm] object SystemIntrinsics extends NamedIntrinsicTheme {
  /** The canonical names, one shared object each. */
  val print: BeEntityName = BeEntityName.fromUniversalNameInParts("print")
  val printToErr: BeEntityName = BeEntityName.fromUniversalNameInParts("print_to_err")
  val printInline: BeEntityName = BeEntityName.fromUniversalNameInParts("print_inline")
  val printInlineToErr: BeEntityName = BeEntityName.fromUniversalNameInParts("print_inline_to_err")

  /** The shared name of each console output intrinsic, as the intrinsic table spells it. */
  val sharedName: Map[BeIntrinsic, String] = Map(BeIntrinsic.Print -> "print", BeIntrinsic.PrintErr -> "print_to_err",
    BeIntrinsic.PrintInline -> "print_inline", BeIntrinsic.PrintInlineErr -> "print_inline_to_err")

  private val byAlias: Map[String, NamedIntrinsic] = {
    val out = NamedIntrinsic(print, Some(BeIntrinsic.Print), None)
    val err = NamedIntrinsic(printToErr, Some(BeIntrinsic.PrintErr), None)
    val inlineOut = NamedIntrinsic(printInline, Some(BeIntrinsic.PrintInline), None)
    val inlineErr = NamedIntrinsic(printInlineToErr, Some(BeIntrinsic.PrintInlineErr), None)
    Seq("print", "println", "system.out.println", "java.lang.system.out.println", "systemfunctionality.printtoout",
      "system_functionality.print_to_out").map(_ -> out).toMap ++
      Seq("print_to_err", "system.err.println", "java.lang.system.err.println", "systemfunctionality.printtoerr",
        "system_functionality.print_to_err").map(_ -> err) ++
      Seq("print_inline", "system.out.print", "java.lang.system.out.print", "systemfunctionality.printinlinetoout",
        "system_functionality.print_inline_to_out").map(_ -> inlineOut) ++
      Seq("print_inline_to_err", "system.err.print", "java.lang.system.err.print", "systemfunctionality.printinlinetoerr",
        "system_functionality.print_inline_to_err").map(_ -> inlineErr)
  }

  override def named(written: String): Option[NamedIntrinsic] = byAlias.get(written.trim.toLowerCase)

  override val spellings: Seq[IntrinsicSpelling] = Seq(
    IntrinsicSpelling(Java, Seq("System", "out", "println"), None, None, IntrinsicTheme.shared("print")),
    IntrinsicSpelling(Java, Seq("System", "err", "println"), None, None, IntrinsicTheme.shared("print_to_err")),
    IntrinsicSpelling(Java, Seq("System", "out", "print"), None, None, IntrinsicTheme.shared("print_inline")),
    IntrinsicSpelling(Java, Seq("System", "err", "print"), None, None, IntrinsicTheme.shared("print_inline_to_err")),
    IntrinsicSpelling(Python, Seq("print"), None, None, IntrinsicTheme.shared("print")),
    IntrinsicSpelling(SnapLanguage, Seq("bubble"), None, None, IntrinsicTheme.shared("print")),
    IntrinsicSpelling(SnapLanguage, Seq("doThink"), None, None, IntrinsicTheme.shared("print_to_err")))
}
