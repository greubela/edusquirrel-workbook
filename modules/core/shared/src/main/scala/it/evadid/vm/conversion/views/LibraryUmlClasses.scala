package it.evadid.vm.conversion.views

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.uml.*
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.SourceSteps

/** Read-only boxes of the libraries a program calls, read from each library's API stubs in the language
  * ([[KnownDependencies.api]]) through the same steps as the program's own code: Java's classes, or a Python module's
  * functions. They show the library's real API, members the program does not call included.
  */
private[conversion] object LibraryUmlClasses {
  def apply(language: ProgrammingLanguage, dependency: BeDependency): Vector[UmlClass] =
    KnownDependencies.api(dependency, language).toVector.flatMap { stub => stub.module match {
      case Some(module) => SourceSteps.pythonUmlDiagram(stub.text).toOption.toVector
        .map(read => PythonUmlClasses.named(read.module, BeEntityName.fromCodeString(module), ""))
      case None => SourceSteps.javaUmlDiagram(stub.text).toOption.toVector.flatMap(_.classes)
    } }.map(_.copy(origin = UmlClassOrigin.Library))
}
