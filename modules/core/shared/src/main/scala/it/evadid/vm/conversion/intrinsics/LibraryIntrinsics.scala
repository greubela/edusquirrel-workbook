package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.vm.conversion.dependencies.KnownDependencies

/** Library functions Java calls as static methods of the class their dependency adds (`Web.fetchText`). Turtle commands
  * and console output are themes the binder reads by name ([[TurtleIntrinsics]], [[SystemIntrinsics]]).
  */
private[vm] object LibraryIntrinsics extends IntrinsicTheme {
  override val spellings: Seq[IntrinsicSpelling] =
    KnownDependencies.javaFunctionNames.toSeq.map((path, function) => IntrinsicSpelling(Java, path, None, None, IntrinsicTheme.shared(function)))
}
