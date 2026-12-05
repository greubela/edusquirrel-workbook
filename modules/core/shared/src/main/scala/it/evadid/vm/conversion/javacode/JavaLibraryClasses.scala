package it.evadid.vm.conversion.javacode

import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.layer.{SourceProgram, SourceText}
import it.evadid.vm.conversion.project.ModuleId

/** Classes a Java program holds verbatim from a library (the generated `Turtle`, …): they are their library's, not the
  * program's. They are recognized by their text ([[KnownDependencies.ofJavaDefinition]]), read from the module texts
  * (`texts`, by module id); an edited copy is the program's own.
  */
private[conversion] object JavaLibraryClasses {
  /** The library `owner` is a verbatim class of. */
  def of(texts: Map[ModuleId, String])(owner: JavaClassDef[?]): Option[BeDependency] =
    texts.get(owner.origin.module).flatMap(text => KnownDependencies.ofJavaDefinition(owner.span.text(text)))

  /** Whether `owner` is a library's verbatim class. */
  def isLibrary(texts: Map[ModuleId, String])(owner: JavaClassDef[?]): Boolean = of(texts)(owner).nonEmpty

  /** The text of `read`, a program of one module, without its top-level library classes, trimmed, and the libraries they
    * are of; the text as it is when it holds none.
    */
  def removed(read: SourceProgram[JavaCompilationUnit[?]]): (String, Set[BeDependency]) = {
    val text = read.texts.values.head
    val libraries = read.program.classDefinitions.flatMap(_.statements).collect { case owner: JavaClassDef[?] => owner }
      .flatMap(owner => of(read.texts)(owner).map(owner.span -> _))
    if libraries.isEmpty then (text, Set.empty)
    else (SourceText.remove(text, libraries.map((span, _) => span.start -> span.end)).trim, libraries.map(_._2).toSet)
  }
}
