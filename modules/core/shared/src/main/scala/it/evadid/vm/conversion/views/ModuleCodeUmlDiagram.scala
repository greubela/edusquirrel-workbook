package it.evadid.vm.conversion.views

import it.evadid.vm.uml.*
import it.evadid.vm.editing.text.PythonMethodEditing
import it.evadid.vm.conversion.Pipelines
import it.evadid.vm.conversion.project.{ModuleId, ModuleIdPathBased}
import it.evadid.vm.state.ProgrammingStateTextBased
import it.evadid.vm.conversion.layer.StructurePath

/** The declarations of a language whose texts hold module code (Python, Arduino C) in the same UML model as Java, from
  * the syntax tree (the language's [[Pipelines.TextReading.umlDiagram]]); unfinished source still exposes its
  * declarations.
  */
private[vm] object ModuleCodeUmlDiagram {
  /** The module code's boxes, then each class's of all modules, then the classes module code keeps (a class several modules define, by the first), keyed by
    * the entry that stores it, holding its text and naming its module. Each module holding module code has a box of it:
    * the [[ProgrammingStateTextBased.scriptModule]]'s named `__main__` (also when no module holds any, so module code can
    * be written), the others after their module ([[moduleBoxName]]).
    */
  def apply(state: ProgrammingStateTextBased): UmlClassDiagram =
    Pipelines.textReading(state.associatedLanguage).fold(UmlClassDiagram(Nil))(_.stateDiagram(state))

  private[conversion] def apply(state: ProgrammingStateTextBased, reading: Pipelines.TextReading[?, ModuleCodeUmlClasses.ModuleCodeUml]): UmlClassDiagram = {
    val classes = state.singleModules.flatMap(single => single.definedClasses.toVector.map((key, code) => (key, code, single.module.id)))
      .distinctBy(_._1).map { (key, code, id) =>
        val read = reading.umlDiagram(code).toOption.map(_.classes).getOrElse(UmlClassDiagram(Nil))
        ModuleCodeUmlClasses.named(read.classes.headOption.getOrElse(UmlClass(key, "", code, isAbstract = false, Nil, Nil, UmlClassOrigin.Program)), key, code)
          .copy(module = Some(id)) -> read.relations
      }
    val taken = classes.map(_._1.name).toSet
    val scripts = state.singleModules.filter(single => single.module.id == state.scriptModule || single.mainScript.trim.nonEmpty)
      .map { single =>
        val id = single.module.id
        val script = single.mainScript
        val read = reading.umlDiagram(script).toOption
        val module = read.map(_.module)
          .getOrElse(UmlClass(PythonMethodEditing.module, "", "", isAbstract = false, Nil, Nil, UmlClassOrigin.Program,
            path = Some(StructurePath.moduleCode)))
        val name = Option.when(id != state.scriptModule)(moduleBoxName(id, taken))
        // Classes the module code keeps (an Arduino sketch's structs, which are not owners of their own).
        val kept = read.fold(UmlClassDiagram(Nil))(_.classes)
        (ModuleCodeUmlClasses.named(module, PythonMethodEditing.module, script, name).copy(module = Some(id)),
          kept.classes.filterNot(box => taken(box.name)).map(_.copy(module = Some(id))), kept.relations)
      }
    UmlClassDiagram(scripts.map(_._1) ++ classes.map(_._1) ++ scripts.flatMap(_._2), (classes.flatMap(_._2) ++ scripts.flatMap(_._3)).distinct)
  }

  /** The box name of the module code of a module besides the script module: its file's stem as Python imports it
    * (`shapes/helper.py` gives `helper`), else, when a class has that name, its id.
    */
  private def moduleBoxName(id: ModuleId, taken: Set[String]): String = {
    val stem = id match {
      case path: ModuleIdPathBased => path.fileStem
      case other => other.name
    }
    if stem.isEmpty || taken(stem) || stem == PythonMethodEditing.module.spelling() then id.name else stem
  }
}
