package it.evadid.vm.conversion.views

import it.evadid.core.datastructures.uml.*
import it.evadid.vm.editing.text.PythonMethodEditing
import it.evadid.vm.conversion.Pipelines
import it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased

/** Python declarations in the same UML model as Java, from the syntax tree ([[Pipelines.python.umlDiagram]]);
  * unfinished source still exposes its declarations.
  */
private[vm] object PythonUmlDiagram {
  /** The module code's box (of the [[ProgrammingStateTextBased.scriptModule]]), then each class's of all modules (a class
    * several modules define, by the first), keyed and named by the entry that stores it and holding its text.
    */
  def apply(state: ProgrammingStateTextBased): UmlClassDiagram = {
    val script = state.singleModules.find(_.modules.head.id == state.scriptModule).get.mainScript
    val module = Pipelines.python.umlDiagram(script).toOption.map(_.module)
      .getOrElse(UmlClass(PythonMethodEditing.module, "", "", isAbstract = false, Nil, Nil, UmlClassOrigin.Program,
        path = Some(it.evadid.vm.conversion.layer.StructurePath.moduleCode)))
    val classes = state.singleModules.flatMap(_.definedClasses.toVector).distinctBy(_._1).map { (key, code) =>
      val read = Pipelines.python.umlDiagram(code).toOption.map(_.classes).getOrElse(UmlClassDiagram(Nil))
      PythonUmlClasses.named(read.classes.headOption.getOrElse(UmlClass(key, "", code, isAbstract = false, Nil, Nil, UmlClassOrigin.Program)), key, code) ->
        read.relations
    }
    UmlClassDiagram(PythonUmlClasses.named(module, PythonMethodEditing.module, script) +: classes.map(_._1), classes.flatMap(_._2).distinct)
  }
}
