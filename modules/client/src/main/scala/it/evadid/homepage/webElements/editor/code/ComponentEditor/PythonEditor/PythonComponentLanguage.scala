package it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor

import it.evadid.vm.editing.commits.CodeComponentEditorState

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.uml.{UmlClass, UmlEntityKey}
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaEditorTab
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{CodeComponentEditor, CodeComponentLabels, CodeComponentLanguage, CodeComponentNavigation}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{FragmentCodeEditor, FragmentSource, ProgramOverlays}
import it.evadid.homepage.webElements.editor.config.{CodeMirrorEditorConfig, FractionalEditorMode as Mode}
import it.evadid.util.logging.Logger
import it.evadid.vm.editing.text.{ProgramEntryPoint, PythonMethodEditing}
import it.evadid.vm.naming.BeEntityName

/** Python in a [[CodeComponentEditor]]: its module (`__main__`) and classes, functions edited in a
  * [[PythonFunctionEditor]], the module and classes in a [[PythonClassEditor]], and the [[PythonStructureDialog]].
  */
final class PythonComponentLanguage(dialogLabels: PythonEditorLabels) extends CodeComponentLanguage {
  import PythonComponentLanguage.module
  override type Function = PythonFunctionEditor.Function
  override def sources: FragmentSource[CodeComponentEditorState] = FragmentSource.python
  override def labels: CodeComponentLabels = dialogLabels.component
  override def css: String = "python-component-editor"

  /** The script module's functions are shown by their name, another module's by its box name and theirs, a module's
    * code by its box name.
    */
  override def heading(key: UmlEntityKey, ofFunction: Boolean, moduleCode: Boolean): String = (ofFunction, key.member) match {
    case (true, Some(member)) => if key.className == module.className then member.name else s"${key.className}.${member.name}"
    case _ => if moduleCode then key.className else s"class ${key.className}"
  }

  /** Where the program starts ([[ProgramEntryPoint.python]]): its `main` function or its class's started `main`, else
    * the module code (`__main__`) in Class Mode.
    */
  override def entryPoint(shown: CodeComponentEditorState): CodeComponentNavigation.Position = {
    val whole = CodeComponentNavigation.Position(Mode.Class, Some(module))
    def started(owner: UmlClass => Boolean, name: String) = shown.diagram.classes.find(owner)
      .flatMap(_.functions.find(_.name == name)).fold(whole)(found => CodeComponentNavigation.Position(Mode.Function, Some(found.key)))
    ProgramEntryPoint.python(shown.program) match {
      case ProgramEntryPoint.Python.Function(function) => started(_.key == module, function.name)
      case ProgramEntryPoint.Python.Method(className, function) => started(_.sourceKey == className, function.name)
      case ProgramEntryPoint.Python.Module => whole
    }
  }

  override def functionEditor(logger: Logger, state: Var[CodeComponentEditorState], loading: Signal[String],
      config: Var[CodeMirrorEditorConfig], overlays: ProgramOverlays): FragmentCodeEditor[CodeComponentEditorState, Function] =
    PythonFunctionEditor(logger, state, loading, config, overlays)
  override def classEditor(logger: Logger, state: Var[CodeComponentEditorState], loading: Signal[String],
      config: Var[CodeMirrorEditorConfig], overlays: ProgramOverlays): FragmentCodeEditor[CodeComponentEditorState, BeEntityName] =
    PythonClassEditor(logger, state, loading, config, overlays)

  override def function(state: CodeComponentEditorState, key: UmlEntityKey): Option[Function] =
    for owner <- state.diagram.sourceKey(key); member <- key.member
    yield PythonFunctionEditor.Function(owner, member.name, member.occurrence)

  override def functionKey(state: CodeComponentEditorState, function: Function): Option[UmlEntityKey] =
    state.boxOf(function.owner).flatMap(_.functions.map(_.key).find(_.member.exists(member =>
      member.name == function.name && member.occurrence == function.occurrence)))

  /** Python's dialogs only add entries. */
  override def structure(state: Var[CodeComponentEditorState], reveal: Observer[UmlEntityKey],
      removingShown: Signal[Boolean], addModule: (String, String) => Boolean): CodeComponentLanguage.Structure =
    PythonStructureDialog(CodeComponentLanguage.shownProgram(state), dialogLabels, reveal)
}

object PythonComponentLanguage {
  /** The module's diagram entry. */
  private val module = UmlEntityKey(PythonMethodEditing.module.spelling(), None)

  val forEvaTab: EvaEditorTab = CodeComponentEditor.evaTab(Python, "",
    context => PythonComponentLanguage(context.labels.python))
}
