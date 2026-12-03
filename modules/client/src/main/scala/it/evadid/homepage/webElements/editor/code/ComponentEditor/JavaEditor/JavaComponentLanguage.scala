package it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor

import it.evadid.vm.conversion.ProgrammingStateConverter
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.core.datastructures.uml.{UmlClassDiagram, UmlEntityKey}
import it.evadid.homepage.webElements.editor.code.EvaEditor.ProgrammingStateView
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaEditorTab
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{CodeComponentEditor, CodeComponentLabels, CodeComponentLanguage, CodeComponentNavigation}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{CodeComponentEditorState, FragmentCodeEditor, FragmentSource}
import it.evadid.homepage.webElements.editor.config.{CodeMirrorEditorConfig, FractionalEditorMode as Mode}
import it.evadid.util.logging.Logger
import it.evadid.vm.code.defining.{BeDependency, BeUnknownDependency}
import it.evadid.vm.editing.text.ProgramEntryPoint
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation

/** Java in a [[CodeComponentEditor]]: its classes, methods edited in a [[JavaFunctionEditor]], classes in a
  * [[JavaClassEditor]], and the [[JavaStructureDialog]].
  */
final class JavaComponentLanguage(dialogLabels: JavaEditorLabels) extends CodeComponentLanguage[CodeComponentEditorState] {
  override type Function = JavaFunctionEditor.Function
  override def sources: FragmentSource[CodeComponentEditorState] = FragmentSource.java
  override def labels: CodeComponentLabels = dialogLabels.component
  override def css: String = "java-component-editor"

  override def diagram(state: CodeComponentEditorState): UmlClassDiagram = ProgrammingStateConverter.umlDiagram(state.program)
  override def external(libraries: Seq[BeDependency], unknown: Option[BeUnknownDependency]): UmlClassDiagram =
    ProgrammingStateConverter.externalUmlDiagram(Java, libraries, unknown)
  override def parse(source: String, current: CodeComponentEditorState): CodeComponentEditorState = current.withText(source)
  override def heading(key: UmlEntityKey, ofFunction: Boolean): String =
    if ofFunction then key.member.fold("")(member => s"${key.className}.${member.name}") else s"class ${key.className}"

  /** Where the program starts ([[ProgramEntryPoint.java]]): its `main` method, else its main class. */
  override def entryPoint(shown: CodeComponentEditorState): CodeComponentNavigation.Position = {
    val state = shown.program
    def at(mode: Mode, key: Option[UmlEntityKey]) =
      key.fold(CodeComponentNavigation.Position(Mode.Program, None))(found => CodeComponentNavigation.Position(mode, Some(found)))
    ProgramEntryPoint.java(state) match {
      case ProgramEntryPoint.Java.Method(className, function) => at(Mode.Function,
        ProgrammingStateConverter.umlDiagram(state).key(className, Some(state.definedClasses(className).substring(function.span.start, function.span.end))))
      case ProgramEntryPoint.Java.Class(className) => at(Mode.Class, ProgrammingStateConverter.umlDiagram(state).key(className))
      case ProgramEntryPoint.Java.Whole => CodeComponentNavigation.Position(Mode.Program, None)
    }
  }

  override def functionEditor(logger: Logger, state: Var[CodeComponentEditorState], loading: Signal[String],
      config: Var[CodeMirrorEditorConfig], diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]]): FragmentCodeEditor[CodeComponentEditorState, Function] =
    JavaFunctionEditor(logger, state, loading, config, diagnostics)
  override def classEditor(logger: Logger, state: Var[CodeComponentEditorState], loading: Signal[String],
      config: Var[CodeMirrorEditorConfig], diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]]): FragmentCodeEditor[CodeComponentEditorState, BeEntityName] =
    JavaClassEditor(logger, state, loading, config, diagnostics)

  override def function(state: CodeComponentEditorState, key: UmlEntityKey): Option[Function] = {
    val classes = diagram(state)
    for className <- classes.sourceKey(key); entity <- classes.entity(key); function <- JavaFunctionEditor.find(state, className, entity.fullCode)
    yield function
  }

  override def functionKey(state: CodeComponentEditorState, function: Function): Option[UmlEntityKey] = {
    val code = state.definedClasses.get(function.className).filter(_.length >= function.method.span.end).map(function.method.span.text)
    code.flatMap(found => diagram(state).key(function.className, Some(found)))
  }

  override def structure(state: Var[CodeComponentEditorState], reveal: Observer[UmlEntityKey],
      removingShown: Signal[Boolean]): CodeComponentLanguage.Structure =
    JavaStructureDialog(CodeComponentLanguage.shownProgram(state), dialogLabels, reveal, removingShown)
}

object JavaComponentLanguage {
  val forEvaTab: EvaEditorTab = CodeComponentEditor.evaTab(Java, " eva-editor--java",
    answer => ProgrammingStateView(answer, inactive = ProgrammingStateInternalRepresentation.empty(Java)) {
      case value: ProgrammingStateInternalRepresentation if value.associatedLanguage == Java => value
    }((_, value) => value),
    context => JavaComponentLanguage(context.labels.java))
}
