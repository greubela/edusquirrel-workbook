package it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.uml.{UmlClass, UmlEntityKey}
import it.evadid.homepage.webElements.editor.code.EvaEditor.ProgrammingStateView
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaEditorTab
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{CodeComponentEditor, CodeComponentLabels, CodeComponentLanguage, CodeComponentNavigation}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{CodeComponentEditorState, FragmentCodeEditor, FragmentSource, ProgramOverlays}
import it.evadid.homepage.webElements.editor.config.{CodeMirrorEditorConfig, FractionalEditorMode as Mode}
import it.evadid.util.logging.Logger
import it.evadid.vm.editing.text.{ProgramEntryPoint, PythonMethodEditing}
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation

/** Python in a [[CodeComponentEditor]]: its module (`__main__`) and classes, functions edited in a
  * [[PythonFunctionEditor]], the module and classes in a [[PythonClassEditor]], and the [[PythonStructureDialog]].
  */
final class PythonComponentLanguage(dialogLabels: PythonEditorLabels) extends CodeComponentLanguage {
  import PythonComponentLanguage.module
  override type Function = PythonFunctionEditor.Function
  override def sources: FragmentSource[CodeComponentEditorState] = FragmentSource.python
  override def labels: CodeComponentLabels = dialogLabels.component
  override def css: String = "python-component-editor"

  /** The module's functions are shown by their name, the module itself by its diagram name. */
  override def heading(key: UmlEntityKey, ofFunction: Boolean): String = (ofFunction, key.member) match {
    case (true, Some(member)) => if key.className == module.className then member.name else s"${key.className}.${member.name}"
    case _ => if key.className == module.className then key.className else s"class ${key.className}"
  }

  /** Where the program starts ([[ProgramEntryPoint.python]]): its `main` function or its class's started `main`, else the whole program. */
  override def entryPoint(shown: CodeComponentEditorState): CodeComponentNavigation.Position = {
    val whole = CodeComponentNavigation.Position(Mode.Program, Some(module))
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
    state.diagram.classes.find(_.sourceKey == function.owner).flatMap(_.functions.map(_.key).find(_.member.exists(member =>
      member.name == function.name && member.occurrence == function.occurrence)))

  /** Python's dialogs only add entries. */
  override def structure(state: Var[CodeComponentEditorState], reveal: Observer[UmlEntityKey],
      removingShown: Signal[Boolean]): CodeComponentLanguage.Structure =
    PythonStructureDialog(CodeComponentLanguage.shownProgram(state), dialogLabels, reveal)
}

object PythonComponentLanguage {
  /** The module's diagram entry. */
  private val module = UmlEntityKey(PythonMethodEditing.module.spelling(), None)

  val forEvaTab: EvaEditorTab = CodeComponentEditor.evaTab(Python, "",
    answer => ProgrammingStateView(answer, inactive = ProgrammingStateInternalRepresentation.empty(Python)) {
      case value: ProgrammingStateInternalRepresentation if value.associatedLanguage == Python => value
    }((_, value) => value),
    context => PythonComponentLanguage(context.labels.python))
}
