package it.evadid.vm.pipeline.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.vm.conversion.dependencies.KnownDependencies

/** Library functions Java calls as static methods of the class their dependency adds (`Web.fetchText`). Turtle commands
  * and console output bind by their names in the binder ([[it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand]],
  * [[it.evadid.vm.naming.KnownBeEntityNames]]); the number list and sudoku are data libraries
  * ([[it.evadid.vm.simulation.data.DataLibraries]]).
  */
object LibraryIntrinsics extends IntrinsicTheme {
  override val spellings: Seq[IntrinsicSpelling] =
    KnownDependencies.javaFunctionNames.toSeq.map((path, function) => IntrinsicSpelling(Java, path, None, None, IntrinsicTheme.shared(function)))
}
