package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{Java, SnapLanguage}
import it.evadid.vm.code.defining.BeIntrinsic

/** Library functions Java calls as static methods of the class their dependency adds (`Web.fetchText`), and Snap's
  * `url` reporter, which fetches a text. Turtle commands
  * and console output are themes the binder reads by name ([[TurtleIntrinsics]], [[SystemIntrinsics]]).
  */
private[vm] object LibraryIntrinsics extends IntrinsicTheme {
  override val spellings: Seq[IntrinsicSpelling] =
    Seq(IntrinsicSpelling(Java, Seq("Web", "fetchText"), None, None, IntrinsicTheme.shared(BeIntrinsic.FetchText)),
      IntrinsicSpelling(SnapLanguage, Seq("reportURL"), Some(1), None, IntrinsicTheme.shared(BeIntrinsic.FetchText)))
}
