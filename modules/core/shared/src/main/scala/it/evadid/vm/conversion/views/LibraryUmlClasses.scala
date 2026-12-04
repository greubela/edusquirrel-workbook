package it.evadid.vm.conversion.views

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.uml.*
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.Pipelines

/** Read-only boxes of the libraries a program calls, read from each library's API stubs in the language
  * ([[KnownDependencies.api]]) through the same steps as the program's own code, by the language's reading
  * ([[Pipelines.TextReading.libraryClasses]]): Java's classes, or a Python module's functions. They show the library's
  * real API, members the program does not call included.
  */
private[conversion] object LibraryUmlClasses {
  def apply(language: ProgrammingLanguage, dependency: BeDependency): Vector[UmlClass] =
    Pipelines.textReading(language).toVector.flatMap(reading => KnownDependencies.api(dependency, language).toVector.flatMap(reading.libraryClasses))
      .map(_.copy(origin = UmlClassOrigin.Library))
}
