package it.evadid.vm.conversion.views

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.uml.*
import it.evadid.vm.code.defining.{BeDependency, SharedFunction}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.Pipelines
import it.evadid.vm.conversion.intrinsics.SharedOperations

/** Read-only boxes of the libraries a program calls, read from each library's API stubs in the language
  * ([[KnownDependencies.api]]) through the same steps as the program's own code, by the language's reading
  * ([[Pipelines.TextReading.libraryDiagram]]): Java's classes, or a Python module's functions. They show the library's
  * real API, members the program does not call included; each member knows what calls of it mean
  * ([[UmlMember.functions]], by [[SharedOperations.functions]]).
  */
private[conversion] object LibraryUmlClasses {
  def apply(language: ProgrammingLanguage, dependency: BeDependency): Vector[UmlClass] =
    Pipelines.textReading(language).toVector.flatMap(reading => KnownDependencies.api(dependency, language).toVector.flatMap(stub =>
      meaning(language, reading.libraryDiagram(stub)))).map(_.copy(origin = UmlClassOrigin.Library(Set(dependency))))

  /** The boxes of `library`, each member with the functions of the calls through it: a class's or module's own member by
    * the class's name (`Turtle.forward`, `math.sqrt`) or, imported from its module, alone (`print`), a method of an
    * object another class holds by the way there (`System.out.println`), and the attribute holding it with those of its
    * methods (`System.out`).
    */
  private def meaning(language: ProgrammingLanguage, library: UmlClassDiagram): Seq[UmlClass] = {
    val held = library.relations.flatMap(relation => relation.role.map(role => (relation.from, role, relation.to)))

    def called(path: String*): Set[SharedFunction] = SharedOperations.functions(language, path)

    def functions(box: UmlClass, member: String): Set[SharedFunction] = {
      val own = Some(called(box.name, member)).filter(_.nonEmpty).getOrElse(called(member))
      val throughHolder = held.collect { case (holder, role, held) if held == box.name => called(holder, role, member) }
      val ofHeld = held.collect { case (holder, `member`, held) if holder == box.name => library.classes.filter(_.name == held) }.flatten
        .flatMap(_.functions).map(method => called(box.name, member, method.name))
      (own +: (throughHolder ++ ofHeld)).flatten.toSet
    }

    library.classes.map(box => box.withMembers(_.map(member => member.copy(functions = functions(box, member.name)))))
  }
}
