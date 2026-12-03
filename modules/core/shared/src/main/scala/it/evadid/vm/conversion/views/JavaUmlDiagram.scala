package it.evadid.vm.conversion.views

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.core.datastructures.uml.*
import it.evadid.vm.code.defining.{BeDependency, BeUnknownDependency}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.SourceSteps
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation

/** Java classes in the language-independent UML model, from the syntax tree ([[SourceSteps.javaUmlDiagram]]). */
private[vm] object JavaUmlDiagram {
  /** The classes of `state`, each box keyed by the entry that stores its class. A class whose text holds no readable
    * class is a box of its text without members. A verbatim library definition (the generated `Turtle`) is a
    * read-only library box; an edited copy is the program's own class.
    */
  def apply(state: ProgrammingStateInternalRepresentation): UmlClassDiagram = {
    val modules = state.definedClasses.toSeq.map { (sourceKey, code) =>
      val read = diagram(code)
      if read.classes.isEmpty then UmlClassDiagram(Seq(UmlClass(sourceKey, sourceKey.universalInterpretation(), code.trim, isAbstract = false,
        Nil, Nil, UmlClassOrigin.Program)))
      else read.copy(classes = read.classes.map(_.copy(sourceKey = sourceKey)))
    }
    UmlClassDiagram(modules.flatMap(_.classes), modules.flatMap(_.relations).distinct)
  }

  /** Read-only boxes of what a program uses without defining it ([[ExternalUmlClasses]]): the classes of the
    * libraries it calls, as Java calls them ([[LibraryUmlClasses]]), and of its unknown dependency. `java.lang`'s
    * `System` is always known, so an unknown `System.out2` is an implied member of its library box.
    */
  def external(libraries: Seq[BeDependency], unknown: Option[BeUnknownDependency]): UmlClassDiagram = {
    val implied = unknown.toSeq.flatMap(dependency => dependency.rootClasses ++ dependency.memberClasses).map(_.name.spelling()).toSet
    val java = LibraryUmlClasses(Java, KnownDependencies.system).filter(value => implied(value.name))
    ExternalUmlClasses(libraries.flatMap(LibraryUmlClasses(Java, _)) ++ java, unknown)
  }

  private def diagram(code: String): UmlClassDiagram = SourceSteps.javaUmlDiagram(code).toOption.getOrElse(UmlClassDiagram(Nil))

}
