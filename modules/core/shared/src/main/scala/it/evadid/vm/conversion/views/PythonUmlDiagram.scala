package it.evadid.vm.conversion.views

import it.evadid.core.datastructures.uml.*
import it.evadid.vm.editing.text.PythonMethodEditing
import it.evadid.vm.conversion.Pipelines
import it.evadid.vm.conversion.project.{ModuleId, ModuleIdPathBased}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased

/** Python declarations in the same UML model as Java, from the syntax tree ([[Pipelines.python.umlDiagram]]);
  * unfinished source still exposes its declarations.
  */
private[vm] object PythonUmlDiagram {
  /** The module code's boxes, then each class's of all modules (a class several modules define, by the first), keyed by
    * the entry that stores it, holding its text and naming its module. Each module holding module code has a box of it:
    * the [[ProgrammingStateTextBased.scriptModule]]'s named `__main__` (also when no module holds any, so module code can
    * be written), the others after their module ([[moduleBoxName]]).
    */
  def apply(state: ProgrammingStateTextBased): UmlClassDiagram = {
    val classes = state.singleModules.flatMap(single => single.definedClasses.toVector.map((key, code) => (key, code, single.modules.head.id)))
      .distinctBy(_._1).map { (key, code, id) =>
        val read = Pipelines.python.umlDiagram(code).toOption.map(_.classes).getOrElse(UmlClassDiagram(Nil))
        PythonUmlClasses.named(read.classes.headOption.getOrElse(UmlClass(key, "", code, isAbstract = false, Nil, Nil, UmlClassOrigin.Program)), key, code)
          .copy(module = Some(id)) -> read.relations
      }
    val taken = classes.map(_._1.name).toSet
    val scripts = state.singleModules.filter(single => single.modules.head.id == state.scriptModule || single.mainScript.trim.nonEmpty)
      .map { single =>
        val id = single.modules.head.id
        val script = single.mainScript
        val module = Pipelines.python.umlDiagram(script).toOption.map(_.module)
          .getOrElse(UmlClass(PythonMethodEditing.module, "", "", isAbstract = false, Nil, Nil, UmlClassOrigin.Program,
            path = Some(it.evadid.vm.conversion.layer.StructurePath.moduleCode)))
        val name = Option.when(id != state.scriptModule)(moduleBoxName(id, taken))
        PythonUmlClasses.named(module, PythonMethodEditing.module, script, name).copy(module = Some(id))
      }
    UmlClassDiagram(scripts ++ classes.map(_._1), classes.flatMap(_._2).distinct)
  }

  /** The box name of the module code of a module besides the script module: its file's stem as Python imports it
    * (`shapes/helper.py` gives `helper`), else, when a class has that name, its id.
    */
  private def moduleBoxName(id: ModuleId, taken: Set[String]): String = {
    val stem = id match {
      case path: ModuleIdPathBased => path.stem.substring(path.stem.lastIndexOf('/') + 1)
      case other => other.name
    }
    if stem.isEmpty || taken(stem) || stem == PythonMethodEditing.module.spelling() then id.name else stem
  }
}
