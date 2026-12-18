package it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor

import it.evadid.vm.editing.commits.CodeComponentEditorState

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.core.datastructures.uml.UmlEntityKey
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaEditorTab
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{CodeComponentEvaTab, CodeComponentLabels, CodeComponentLanguage, CodeComponentNavigation}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{FragmentSource, OwnerCodeEditor, ProgramOverlays}
import it.evadid.homepage.webElements.editor.config.CodeMirrorEditorConfig
import it.evadid.core.datastructures.user.FractionalEditorMode as Mode
import it.evadid.util.logging.Logger
import it.evadid.vm.editing.text.{ProgramEntryPoint, PythonMethodEditing}

/** Java in a [[CodeComponentEditor]]: its classes edited in a [[JavaClassEditor]], and the [[JavaStructureDialog]]. */
final class JavaComponentLanguage(dialogLabels: JavaEditorLabels) extends CodeComponentLanguage {
  override def sources: FragmentSource = FragmentSource.java

  override def labels: CodeComponentLabels = dialogLabels.component

  override def css: String = "java-component-editor"

  override def heading(key: UmlEntityKey, moduleCode: Boolean): String =
    if moduleCode then key.className else s"class ${key.className}"

  /** Where the program starts ([[ProgramEntryPoint.java]]): its `main` method in its class, else its main class, else the box of a
    * `.jsh` module's module code, else the box of its first class (a compilation unit's loose code, `Main`), else the
    * diagram.
    */
  override def entryPoint(shown: CodeComponentEditorState): CodeComponentNavigation.Position = {
    val state = shown.program

    def at(key: Option[UmlEntityKey]) =
      key.fold(CodeComponentNavigation.Position(Mode.Uml, None))(found => CodeComponentNavigation.Position(Mode.Class, Some(found)))

    ProgramEntryPoint.java(state.state) match {
      case ProgramEntryPoint.Java.Method(className, function) =>
        at(shown.diagram.key(className, state.definedClasses.get(className).map(_.substring(function.span.start, function.span.end))))
      case ProgramEntryPoint.Java.Class(className) => at(shown.diagram.key(className))
      case ProgramEntryPoint.Java.Whole => at(
        (if state.holdsModuleCode then Some(PythonMethodEditing.module) else state.definedClasses.keys.headOption).flatMap(shown.boxOf).map(_.key))
    }
  }

  override def classEditor(logger: Logger, state: Var[CodeComponentEditorState], loading: Signal[String],
      config: Var[CodeMirrorEditorConfig], overlays: ProgramOverlays, focus: Signal[Option[UmlEntityKey]]): OwnerCodeEditor =
    JavaClassEditor(logger, state, loading, config, overlays, focus)

  override def structure(state: Var[CodeComponentEditorState], reveal: Observer[UmlEntityKey],
      removingShown: Signal[Boolean], addModule: (String, String) => Boolean): CodeComponentLanguage.Structure =
    JavaStructureDialog(CodeComponentLanguage.shownProgram(state), dialogLabels, reveal, removingShown, addModule)
}

object JavaComponentLanguage {
  val forEvaTab: EvaEditorTab = CodeComponentEvaTab(Java, " eva-editor--java",
    context => JavaComponentLanguage(context.labels.java))
}
