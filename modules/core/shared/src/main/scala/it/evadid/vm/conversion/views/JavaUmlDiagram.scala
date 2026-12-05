package it.evadid.vm.conversion.views

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.core.datastructures.uml.*
import it.evadid.vm.conversion.{Pipelines, ProgrammingStateConverter}
import it.evadid.vm.conversion.project.{ModuleId, ModuleIdPathBased}
import it.evadid.vm.editing.text.PythonMethodEditing
import it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased

/** Java classes in the language-independent UML model, from the syntax tree ([[Pipelines.java.umlDiagram]]). */
private[conversion] object JavaUmlDiagram {
  /** The classes of all modules of `state`, each box keyed by the entry that stores its class and naming its module (a
    * class several modules define, by the first). A class whose text holds no readable class (a compilation unit's loose
    * code, `Main`) is a box of its text without members. A verbatim library definition (the generated `Turtle`) is a
    * read-only library box; an edited copy is the program's own class. Each `.jsh` module's module code (its loose
    * statements, methods and static fields) is a box of its own before the classes ([[moduleBox]]).
    */
  def apply(state: ProgrammingStateTextBased): UmlClassDiagram = {
    val modules = state.singleModules.flatMap(single => single.definedClasses.toSeq.map((key, code) => (key, code, single.modules.head.id)))
      .distinctBy(_._1).map { (sourceKey, code, id) =>
        val read = diagram(code)
        if read.classes.isEmpty then UmlClassDiagram(Seq(UmlClass(sourceKey, sourceKey.universalInterpretation(), code.trim, isAbstract = false,
          Nil, Nil, UmlClassOrigin.Program, module = Some(id))))
        else read.copy(classes = read.classes.map(_.copy(sourceKey = sourceKey, module = Some(id))))
      }
    val classes = modules.flatMap(_.classes)
    val scripts = state.singleModules.filter(_.holdsModuleCode).foldLeft(Vector.empty[UmlClass]) { (done, single) =>
      done :+ moduleBox(single, (classes ++ done).map(_.name).toSet)
    }
    UmlClassDiagram(scripts ++ classes, modules.flatMap(_.relations).distinct)
  }

  /** The box of the module code of the `.jsh` module `single`, stored as [[PythonMethodEditing.module]]: named `Main`
    * (the class Java's global code runs in), else, when a box has that name (`taken`), after its module.
    */
  private def moduleBox(single: ProgrammingStateTextBased, taken: Set[String]): UmlClass = {
    val id = single.modules.head.id
    val code = single.mainScript
    val view = ProgrammingStateConverter.source(code, Java)
    val name = if !taken("Main") then "Main" else moduleName(id, taken)
    JavaUmlClasses.moduleBox(PythonMethodEditing.module, name, code, view.declarations, view.moduleCodeDefinitions).copy(module = Some(id))
  }

  /** The file's stem (`scripts/draw.jsh` gives `draw`), else, when a box has that name, the module's id. */
  private def moduleName(id: ModuleId, taken: Set[String]): String = {
    val stem = id match {
      case path: ModuleIdPathBased => path.stem.substring(path.stem.lastIndexOf('/') + 1)
      case other => other.name
    }
    if stem.isEmpty || taken(stem) then id.name else stem
  }

  private def diagram(code: String): UmlClassDiagram = Pipelines.java.umlDiagram(code).toOption.getOrElse(UmlClassDiagram(Nil))

}
