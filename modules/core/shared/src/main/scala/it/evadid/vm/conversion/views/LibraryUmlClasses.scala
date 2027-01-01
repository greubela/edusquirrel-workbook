package it.evadid.vm.conversion.views

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.uml.*
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.{KnownDependencies, LibraryStub}
import it.evadid.vm.conversion.Pipelines

/** Read-only boxes of the libraries a program calls, read from each library's API stubs in the language
  * ([[KnownDependencies.api]]) through the same steps as the program's own code, by the language's reading
  * ([[Pipelines.TextReading.libraryDiagram]]): Java's classes, or a Python module's functions. They show the library's
  * real API, members the program does not call included; each member knows how a program
  * writes it ([[UmlMember.paths]]).
  */
private[conversion] object LibraryUmlClasses {
  def apply(language: ProgrammingLanguage, dependency: BeDependency): Vector[UmlClass] =
    Pipelines.textReading(language).toVector.flatMap(reading => KnownDependencies.api(dependency, language).toVector.flatMap(stub =>
      written(stub, reading.libraryDiagram(stub)))).map(_.copy(origin = UmlClassOrigin.Library(Set(dependency))))

  /** The boxes of `library`, `stub`'s diagram, each member with the paths a program writes it by: its class's or module's
    * name and its own (`Turtle.forward`, `math.sqrt`), its own alone where the program needs no import
    * ([[LibraryStub.calledAlone]]: `print`), and a method of an object another class holds by the way there
    * (`System.out.println`).
    */
  private def written(stub: LibraryStub, library: UmlClassDiagram): Seq[UmlClass] = library.classes.map { box =>
    val holders = library.relations.collect { case UmlRelation(holder, box.name, _, Some(role), _) => Seq(holder, role) }
    val ways = if stub.calledAlone then Seq(Nil) else Seq(box.name) +: holders
    box.withMembers(_.map(member => member.copy(paths = ways.map(_ :+ member.name).toSet)))
  }
}
