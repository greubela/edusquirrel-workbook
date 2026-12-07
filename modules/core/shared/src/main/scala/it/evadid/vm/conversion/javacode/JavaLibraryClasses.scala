package it.evadid.vm.conversion.javacode

import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.layer.{SourceProgram, SourceText}
import it.evadid.vm.conversion.project.ModuleId

/** Classes a Java program holds from a library (the generated `Turtle`, …): they are their library's, not the
  * program's. They are recognized by their name ([[KnownDependencies.ofJavaClass]]), so an older or changed copy is
  * replaced by the current library.
  */
private[conversion] object JavaLibraryClasses {
  /** The library `owner` is the class of. */
  def of(owner: JavaClassDef[?]): Option[BeDependency] = KnownDependencies.ofJavaClass(owner.name)

  /** Whether `owner` is a library's class. */
  def isLibrary(owner: JavaClassDef[?]): Boolean = of(owner).nonEmpty

  /** The text of `read`, a program of one module, without its top-level library classes, trimmed, and the libraries they
    * are of; the text as it is when it holds none.
    */
  def removed(read: SourceProgram[JavaCompilationUnit[?]]): (String, Set[BeDependency]) = {
    val text = read.texts.values.head
    val libraries = read.program.classDefinitions.flatMap(_.statements).collect { case owner: JavaClassDef[?] => owner }
      .flatMap(owner => of(owner).map(owner.span -> _))
    if libraries.isEmpty then (text, Set.empty)
    else (SourceText.remove(text, libraries.map((span, _) => span.start -> span.end)).trim, libraries.map(_._2).toSet)
  }
}
