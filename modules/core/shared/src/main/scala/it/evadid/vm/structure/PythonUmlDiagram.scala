package it.evadid.vm.structure

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.uml.*
import it.evadid.vm.code.defining.{BeDependency, BeUnknownDependency}
import it.evadid.vm.editing.PythonMethodEditing
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.pipeline.ControllerPipelines
import it.evadid.vm.pipeline.uml.LibraryUmlClasses
import it.evadid.workbook.interactions.programming.state.ProgrammingStatePythonStructured

/** Python declarations in the same UML model as Java, from the syntax tree ([[ControllerPipelines.pythonUml]]);
  * unfinished source still exposes its declarations.
  */
object PythonUmlDiagram {
  /** The module code as a box of its functions and variables, then each class, keyed by the entry that stores it. A class
    * entry whose text holds no readable class is a box of its text without members.
    */
  def apply(state: ProgrammingStatePythonStructured): UmlClassDiagram = {
    val module = ControllerPipelines.pythonUml(state.mainScript).toOption.map(read => named(read.module, PythonMethodEditing.module, state.mainScript))
    val classes = state.definedClasses.toVector.map { (key, code) =>
      val read = ControllerPipelines.pythonUml(code).toOption.fold(UmlClassDiagram(Nil))(_.classes)
      if read.classes.isEmpty then UmlClassDiagram(Seq(UmlClass(key, key.spelling(), code, isAbstract = false, Nil, Nil, UmlClassOrigin.Program)))
      else read.copy(classes = read.classes.map(owner => owner.copy(sourceKey = key, code = if owner == read.classes.head then code else owner.code)))
    }
    UmlClassDiagram(module.toSeq ++ classes.flatMap(_.classes), classes.flatMap(_.relations).distinct)
  }

  /** Read-only boxes of what a program uses without defining it ([[ExternalUmlClasses]]): the modules of the
    * libraries it calls, as Python calls them ([[LibraryUmlClasses]]), and its unknown dependency, so `turtle.spin` is an
    * implied member of `turtle`.
    */
  def external(libraries: Seq[BeDependency], unknown: Option[BeUnknownDependency]): UmlClassDiagram =
    ExternalUmlClasses(libraries.flatMap(LibraryUmlClasses(Python, _)), unknown)

  /** `box` as the module `key` stored as `code`: its name and its members' keys are the module's. */
  private def named(box: UmlClass, key: BeEntityName, code: String): UmlClass = {
    val name = key.spelling()
    def rekeyed(members: Seq[UmlMember]) = members.map(member => member.copy(key = member.key.copy(className = name)))
    box.copy(sourceKey = key, name = name, code = code, attributes = rekeyed(box.attributes), functions = rekeyed(box.functions))
  }
}
