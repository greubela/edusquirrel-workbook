package it.evadid.vm.conversion.views

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.uml.*
import it.evadid.vm.code.defining.{BeDependency, LibraryFile}
import it.evadid.vm.conversion.Pipelines
import it.evadid.vm.conversion.project.SourceKind

/** Read-only boxes of the libraries a program calls, read from each library's files in the language
  * ([[BeDependency.filesIn]]) through the same steps as the program's own code, by the language's reading
  * ([[Pipelines.TextReading.libraryDiagram]]): its classes, and a Python module's functions. They show the library's
  * real API, members the program does not call included; each member knows how a program
  * writes it ([[UmlMember.paths]]).
  */
private[conversion] object LibraryUmlClasses {
  def apply(language: ProgrammingLanguage, dependency: BeDependency): Vector[UmlClass] =
    Pipelines.textReading(language).toVector.flatMap(reading => dependency.filesIn(language).toVector.flatMap(file =>
      written(file, reading.libraryDiagram(file), moduleCode = SourceKind.holdsModuleCode(language)))).map(_.copy(origin = UmlClassOrigin.Library(Set(dependency))))

  /** The boxes of `library`, `file`'s diagram, each member with the paths a program writes it by: its class's or module's
    * name and its own (`Turtle.forward`, `math.sqrt`), its own alone where the program needs no import
    * (`print`), and a method of an object another class holds by the way there
    * (`System.out.println`).
    */
  private def written(file: LibraryFile, library: UmlClassDiagram, moduleCode: Boolean): Seq[UmlClass] = library.classes.map { box =>
    val holders = library.relations.collect { case UmlRelation(holder, box.name, _, Some(role), _) => Seq(holder, role) }
    val ways = if moduleCode && file.origin == LibraryFile.Origin.Always then Seq(Nil) else Seq(box.name) +: holders
    box.withMembers(_.map(member => member.copy(paths = ways.map(_ :+ member.name).toSet)))
  }
}
