package it.evadid.homepage.webElements.editor.code.component

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{ProgrammingLanguage, Python, Scala}
import it.evadid.homepage.webElements.editor.code.eva.EvaEditorTab
import it.evadid.vm.editing.commits.CodeComponentEditorState
import it.evadid.vm.editing.text.{ProgramEntryPoint, PythonMethodEditing, PythonStructureWriter, ScalaStructureWriter, StructureWriter}
import it.evadid.vm.uml.{UmlClass, UmlEntityKey}
import it.evadid.workbook.session.user.FractionalEditorMode as Mode

/** A language whose modules hold module code beside their classes (Python, Scala) in a [[CodeComponentEditor]]: its
  * module and classes, edited in a [[OwnerCodeEditor]], and the [[StructureDialog]].
  */
final class ModuleComponentLanguage(writer: StructureWriter, override val labels: CodeComponentLabels) extends CodeComponentLanguage {

  import ModuleComponentLanguage.module

  override def sources: OwnerSources = OwnerSources.ofModule(writer.language)

  override def css: String = "module-component-editor"

  /** A module's code is shown by its box name. */
  override def heading(key: UmlEntityKey, moduleCode: Boolean): String =
    if moduleCode then key.className else s"class ${key.className}"

  /** Where the program starts ([[ProgramEntryPoint.module]]): its started function or method in its module or class, else
    * the module code.
    */
  override def entryPoint(shown: CodeComponentEditorState): CodeComponentNavigation.Position = {
    val whole = CodeComponentNavigation.Position(Mode.Class, Some(module))

    def started(owner: UmlClass => Boolean, name: String) = shown.diagram.classes.find(owner)
      .flatMap(_.functions.find(_.name == name)).fold(whole)(found => CodeComponentNavigation.Position(Mode.Class, Some(found.key)))

    ProgramEntryPoint.module(shown.program.state) match {
      case ProgramEntryPoint.ModuleStart.Function(function) => started(_.key == module, function.name)
      case ProgramEntryPoint.ModuleStart.Method(className, function) => started(_.sourceKey == className, function.name)
      case ProgramEntryPoint.ModuleStart.Module => whole
    }
  }

  override def structure(state: Var[CodeComponentEditorState], reveal: Observer[UmlEntityKey],
      removingShown: Signal[Boolean], addModule: (String, String) => Boolean): CodeComponentLanguage.Structure =
    StructureDialog(writer, CodeComponentLanguage.shownProgram(state), labels.structure, reveal, removingShown, addModule)
}

object ModuleComponentLanguage {
  /** The module's diagram entry. */
  private val module = UmlEntityKey(PythonMethodEditing.module.spelling(), None)

  def python(labels: CodeComponentLabels): ModuleComponentLanguage = ModuleComponentLanguage(PythonStructureWriter, labels)

  def scala(labels: CodeComponentLabels): ModuleComponentLanguage = ModuleComponentLanguage(ScalaStructureWriter, labels)

  val pythonTab: EvaEditorTab = CodeComponentEvaTab(Python, "", context => python(context.labels.python), runnable = true)

  val scalaTab: EvaEditorTab = CodeComponentEvaTab(Scala, "", context => scala(context.labels.scala))
}
