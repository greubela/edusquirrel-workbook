package it.evadid.vm.conversion.views

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.uml.*
import it.evadid.vm.code.defining.{BeDependency, BeUnknownDependency}
import it.evadid.vm.editing.text.PythonMethodEditing
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.SourceSteps
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation

/** Python declarations in the same UML model as Java, from the syntax tree ([[SourceSteps.pythonUmlDiagram]]);
  * unfinished source still exposes its declarations.
  */
private[vm] object PythonUmlDiagram {
  /** The module code's box, then each class's, keyed and named by the entry that stores it and holding its text. */
  def apply(state: ProgrammingStateInternalRepresentation): UmlClassDiagram = {
    val module = SourceSteps.pythonUmlDiagram(state.mainScript).toOption.map(_.module)
      .getOrElse(UmlClass(PythonMethodEditing.module, "", "", isAbstract = false, Nil, Nil, UmlClassOrigin.Program,
        path = Some(it.evadid.vm.conversion.layer.StructurePath.moduleCode)))
    val classes = state.definedClasses.toVector.map { (key, code) =>
      val read = SourceSteps.pythonUmlDiagram(code).toOption.map(_.classes).getOrElse(UmlClassDiagram(Nil))
      PythonUmlClasses.named(read.classes.headOption.getOrElse(UmlClass(key, "", code, isAbstract = false, Nil, Nil, UmlClassOrigin.Program)), key, code) ->
        read.relations
    }
    UmlClassDiagram(PythonUmlClasses.named(module, PythonMethodEditing.module, state.mainScript) +: classes.map(_._1), classes.flatMap(_._2).distinct)
  }

  /** Read-only boxes of what a program uses without defining it ([[ExternalUmlClasses]]): the modules of the
    * libraries it calls, as Python calls them ([[LibraryUmlClasses]]), and its unknown dependency, so `turtle.spin` is an
    * implied member of `turtle`.
    */
  def external(libraries: Seq[BeDependency], unknown: Option[BeUnknownDependency]): UmlClassDiagram =
    ExternalUmlClasses(libraries.flatMap(LibraryUmlClasses(Python, _)), unknown)
}
