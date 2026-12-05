package it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor

import it.evadid.vm.editing.commits.CodeComponentEditorState

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.core.datastructures.uml.UmlEntityKey
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaEditorTab
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{CodeComponentEditor, CodeComponentLabels, CodeComponentLanguage, CodeComponentNavigation}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{FragmentCodeEditor, FragmentSource, ProgramOverlays}
import it.evadid.homepage.webElements.editor.config.{CodeMirrorEditorConfig, FractionalEditorMode as Mode}
import it.evadid.util.logging.Logger
import it.evadid.vm.editing.text.{ProgramEntryPoint, PythonMethodEditing}
import it.evadid.vm.naming.BeEntityName

/** Java in a [[CodeComponentEditor]]: its classes, methods edited in a [[JavaFunctionEditor]], classes in a
  * [[JavaClassEditor]], and the [[JavaStructureDialog]].
  */
final class JavaComponentLanguage(dialogLabels: JavaEditorLabels) extends CodeComponentLanguage {
  override type Function = JavaFunctionEditor.Function
  override def sources: FragmentSource[CodeComponentEditorState] = FragmentSource.java
  override def labels: CodeComponentLabels = dialogLabels.component
  override def css: String = "java-component-editor"

  override def heading(key: UmlEntityKey, ofFunction: Boolean, moduleCode: Boolean): String =
    if ofFunction then key.member.fold("")(member => s"${key.className}.${member.name}")
    else if moduleCode then key.className else s"class ${key.className}"

  /** Where the program starts ([[ProgramEntryPoint.java]]): its `main` method, else its main class, else the box of a
    * `.jsh` module's module code, else the box of its first class (a compilation unit's loose code, `Main`), else the
    * diagram.
    */
  override def entryPoint(shown: CodeComponentEditorState): CodeComponentNavigation.Position = {
    val state = shown.program
    def at(mode: Mode, key: Option[UmlEntityKey]) =
      key.fold(CodeComponentNavigation.Position(Mode.Uml, None))(found => CodeComponentNavigation.Position(mode, Some(found)))
    ProgramEntryPoint.java(state) match {
      case ProgramEntryPoint.Java.Method(className, function) => at(Mode.Function,
        shown.diagram.key(className, Some(state.definedClasses(className).substring(function.span.start, function.span.end))))
      case ProgramEntryPoint.Java.Class(className) => at(Mode.Class, shown.diagram.key(className))
      case ProgramEntryPoint.Java.Whole => at(Mode.Class,
        (if state.holdsModuleCode then Some(PythonMethodEditing.module) else state.definedClasses.keys.headOption).flatMap(shown.boxOf).map(_.key))
    }
  }

  override def functionEditor(logger: Logger, state: Var[CodeComponentEditorState], loading: Signal[String],
      config: Var[CodeMirrorEditorConfig], overlays: ProgramOverlays): FragmentCodeEditor[CodeComponentEditorState, Function] =
    JavaFunctionEditor(logger, state, loading, config, overlays)
  override def classEditor(logger: Logger, state: Var[CodeComponentEditorState], loading: Signal[String],
      config: Var[CodeMirrorEditorConfig], overlays: ProgramOverlays): FragmentCodeEditor[CodeComponentEditorState, BeEntityName] =
    JavaClassEditor(logger, state, loading, config, overlays)

  override def function(state: CodeComponentEditorState, key: UmlEntityKey): Option[Function] = {
    val classes = state.diagram
    for className <- classes.sourceKey(key); entity <- classes.entity(key); function <- JavaFunctionEditor.find(state, className, entity.fullCode)
    yield function
  }

  override def functionKey(state: CodeComponentEditorState, function: Function): Option[UmlEntityKey] = {
    val code = sources.source(state, function.className).filter(_.length >= function.method.span.end).map(function.method.span.text)
    for found <- code; box <- state.boxOf(function.className); key <- box.functions.find(_.code.trim == found.trim).map(_.key) yield key
  }

  override def structure(state: Var[CodeComponentEditorState], reveal: Observer[UmlEntityKey],
      removingShown: Signal[Boolean], addModule: (String, String) => Boolean): CodeComponentLanguage.Structure =
    JavaStructureDialog(CodeComponentLanguage.shownProgram(state), dialogLabels, reveal, removingShown, addModule)
}

object JavaComponentLanguage {
  val forEvaTab: EvaEditorTab = CodeComponentEditor.evaTab(Java, " eva-editor--java",
    context => JavaComponentLanguage(context.labels.java))
}
