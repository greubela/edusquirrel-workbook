package it.evadid.vm.structure

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.uml.*
import it.evadid.vm.code.defining.{BeDependency, BeUnknownDependency}
import it.evadid.vm.editing.PythonMethodEditing
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.pipeline.ControllerPipelines
import it.evadid.vm.pipeline.uml.LibraryUmlClasses
import it.evadid.workbook.interactions.programming.state.ProgrammingStatePythonStructured

/** Python declarations in the same UML model as Java, from the syntax tree ([[ControllerPipelines.pythonUmlDiagram]]);
  * unfinished source still exposes its declarations.
  */
object PythonUmlDiagram {
  /** The module code's box, then each class's, keyed and named by the entry that stores it and holding its text. */
  def apply(state: ProgrammingStatePythonStructured): UmlClassDiagram = {
    val module = ControllerPipelines.pythonUmlDiagram(state.mainScript).toOption.map(_.module)
      .getOrElse(UmlClass(PythonMethodEditing.module, "", "", isAbstract = false, Nil, Nil, UmlClassOrigin.Program))
    val classes = state.definedClasses.toVector.map { (key, code) =>
      val read = ControllerPipelines.pythonUmlDiagram(code).toOption.map(_.classes).getOrElse(UmlClassDiagram(Nil))
      named(read.classes.headOption.getOrElse(UmlClass(key, "", code, isAbstract = false, Nil, Nil, UmlClassOrigin.Program)), key, code) ->
        read.relations
    }
    UmlClassDiagram(named(module, PythonMethodEditing.module, state.mainScript) +: classes.map(_._1), classes.flatMap(_._2).distinct)
  }

  /** Read-only boxes of what a program uses without defining it ([[ExternalUmlClasses]]): the modules of the
    * libraries it calls, as Python calls them ([[LibraryUmlClasses]]), and its unknown dependency, so `turtle.spin` is an
    * implied member of `turtle`.
    */
  def external(libraries: Seq[BeDependency], unknown: Option[BeUnknownDependency]): UmlClassDiagram =
    ExternalUmlClasses(libraries.flatMap(LibraryUmlClasses(Python, _)), unknown)

  /** `box` as the entry `key` stored as `code`: its name and its members' keys are the entry's. */
  private def named(box: UmlClass, key: BeEntityName, code: String): UmlClass = {
    val name = key.spelling()
    def rekeyed(members: Seq[UmlMember]) = members.map(member => member.copy(key = member.key.copy(className = name)))
    box.copy(sourceKey = key, name = name, code = code, attributes = rekeyed(box.attributes), functions = rekeyed(box.functions))
  }
}
