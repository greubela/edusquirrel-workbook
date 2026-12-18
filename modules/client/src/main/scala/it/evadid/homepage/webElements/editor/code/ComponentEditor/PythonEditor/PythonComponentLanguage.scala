package it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor

import it.evadid.vm.editing.commits.CodeComponentEditorState

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.uml.{UmlClass, UmlEntityKey}
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaEditorTab
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{CodeComponentEvaTab, CodeComponentLabels, CodeComponentLanguage, CodeComponentNavigation}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{FragmentSource, OwnerCodeEditor, ProgramOverlays}
import it.evadid.homepage.webElements.editor.config.CodeMirrorEditorConfig
import it.evadid.core.datastructures.user.FractionalEditorMode as Mode
import it.evadid.util.logging.Logger
import it.evadid.vm.editing.text.{ProgramEntryPoint, PythonMethodEditing}

/** Python in a [[CodeComponentEditor]]: its module (`__main__`) and classes, edited in a [[PythonClassEditor]], and the
  * [[PythonStructureDialog]].
  */
final class PythonComponentLanguage(dialogLabels: PythonEditorLabels) extends CodeComponentLanguage {

  import PythonComponentLanguage.module

  override def sources: FragmentSource = FragmentSource.python

  override def labels: CodeComponentLabels = dialogLabels.component

  override def css: String = "python-component-editor"

  /** A module's code is shown by its box name. */
  override def heading(key: UmlEntityKey, moduleCode: Boolean): String =
    if moduleCode then key.className else s"class ${key.className}"

  /** Where the program starts ([[ProgramEntryPoint.python]]): its `main` function or its class's started `main` in its
    * module or class, else the module code (`__main__`).
    */
  override def entryPoint(shown: CodeComponentEditorState): CodeComponentNavigation.Position = {
    val whole = CodeComponentNavigation.Position(Mode.Class, Some(module))

    def started(owner: UmlClass => Boolean, name: String) = shown.diagram.classes.find(owner)
      .flatMap(_.functions.find(_.name == name)).fold(whole)(found => CodeComponentNavigation.Position(Mode.Class, Some(found.key)))

    ProgramEntryPoint.python(shown.program.state) match {
      case ProgramEntryPoint.Python.Function(function) => started(_.key == module, function.name)
      case ProgramEntryPoint.Python.Method(className, function) => started(_.sourceKey == className, function.name)
      case ProgramEntryPoint.Python.Module => whole
    }
  }

  override def classEditor(logger: Logger, state: Var[CodeComponentEditorState], loading: Signal[String],
      config: Var[CodeMirrorEditorConfig], overlays: ProgramOverlays, focus: Signal[Option[UmlEntityKey]]): OwnerCodeEditor =
    PythonClassEditor(logger, state, loading, config, overlays, focus)

  /** Python's dialogs only add entries. */
  override def structure(state: Var[CodeComponentEditorState], reveal: Observer[UmlEntityKey],
      removingShown: Signal[Boolean], addModule: (String, String) => Boolean): CodeComponentLanguage.Structure =
    PythonStructureDialog(CodeComponentLanguage.shownProgram(state), dialogLabels, reveal)
}

object PythonComponentLanguage {
  /** The module's diagram entry. */
  private val module = UmlEntityKey(PythonMethodEditing.module.spelling(), None)

  val forEvaTab: EvaEditorTab = CodeComponentEvaTab(Python, "",
    context => PythonComponentLanguage(context.labels.python))
}
