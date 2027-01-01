package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.code.defining.{BeFunctionSignature, BeIntrinsic}
import it.evadid.vm.types.BeDataType

/** Reading a line of the run's input ([[it.evadid.vm.code.defining.BeIntrinsic.ReadLine]]), the shared `read_line` with
  * its prompt: Python's `input(prompt)`, and `input()` with an empty prompt; Java's `WorkbookHelper.readLine(prompt)`,
  * whose class prints the prompt and reads with a shared `Scanner` ([[it.evadid.vm.conversion.dependencies.KnownDependencies.workbookHelper]]).
  * Snap has no reporter that asks: "ask and wait" is a command and "answer" a block of its own, so Snap does not read input.
  */
private[vm] object InputIntrinsics extends IntrinsicTheme {
  override val definitions: Seq[(String, BeFunctionSignature)] =
    Seq(IntrinsicTheme.function("read_line", Seq("prompt" -> BeDataType.String), BeDataType.String, BeIntrinsic.ReadLine))

  override val spellings: Seq[IntrinsicSpelling] = Seq(
    IntrinsicSpelling(Python, Seq("input"), Some(1), None, IntrinsicTheme.shared(BeIntrinsic.ReadLine)),
    IntrinsicSpelling(Java, Seq("WorkbookHelper", "readLine"), Some(1), Some("WorkbookHelper"), IntrinsicTheme.shared(BeIntrinsic.ReadLine)),
    IntrinsicSpelling(Python, Seq("input"), Some(0), None,
      IntrinsicMeaning(BeIntrinsic.ReadLine)(_ => Some(IntrinsicTheme.call(BeIntrinsic.ReadLine, IntrinsicSpelling.option(""))))))
}
