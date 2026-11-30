package it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor

import it.evadid.homepage.webElements.editor.code.uml.JavaEditor.JavaStructureDialog
import it.evadid.homepage.webElements.editor.code.uml.UmlStructure
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.core.datastructures.uml.{UmlClassDiagram, UmlEntityKey}
import it.evadid.homepage.webElements.editor.code.EvaEditor.ProgrammingStateView
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaEditorTab
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{CodeComponentEditor, CodeComponentLabels, CodeComponentLanguage, CodeComponentNavigation}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{FragmentCodeEditor, FragmentSource}
import it.evadid.homepage.webElements.editor.config.{CodeMirrorEditorConfig, FractionalEditorMode as Mode}
import it.evadid.util.logging.Logger
import it.evadid.vm.code.defining.{BeDependency, BeUnknownDependency}
import it.evadid.vm.editing.ProgramEntryPoint
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.structure.JavaUmlDiagram
import it.evadid.workbook.interactions.programming.state.ProgrammingStateJavaStructured

/** Java in a [[CodeComponentEditor]]: its classes, methods edited in a [[JavaFunctionEditor]], classes in a
  * [[JavaClassEditor]], and the [[JavaStructureDialog]].
  */
final class JavaComponentLanguage(dialogLabels: JavaEditorLabels) extends CodeComponentLanguage[ProgrammingStateJavaStructured] {
  override type Function = JavaFunctionEditor.Function
  override def sources: FragmentSource[ProgrammingStateJavaStructured] = FragmentSource.java
  override def labels: CodeComponentLabels = dialogLabels.component
  override def css: String = "java-component-editor"

  override def diagram(state: ProgrammingStateJavaStructured): UmlClassDiagram = JavaUmlDiagram(state)
  override def external(libraries: Seq[BeDependency], unknown: Option[BeUnknownDependency]): UmlClassDiagram =
    JavaUmlDiagram.external(libraries, unknown)
  override def parse(source: String, dependencies: Set[BeDependency]): ProgrammingStateJavaStructured = ProgrammingStateJavaStructured.fromRaw(source, dependencies)
  override def heading(key: UmlEntityKey, ofFunction: Boolean): String =
    if ofFunction then key.member.fold("")(member => s"${key.className}.${member.name}") else s"class ${key.className}"

  /** Where the program starts ([[ProgramEntryPoint.java]]): its `main` method, else its main class. */
  override def entryPoint(state: ProgrammingStateJavaStructured): CodeComponentNavigation.Position = {
    def at(mode: Mode, key: Option[UmlEntityKey]) =
      key.fold(CodeComponentNavigation.Position(Mode.Program, None))(found => CodeComponentNavigation.Position(mode, Some(found)))
    ProgramEntryPoint.java(state) match {
      case ProgramEntryPoint.Java.Method(className, function) => at(Mode.Function,
        JavaUmlDiagram(state).key(className, Some(state.definedClasses(className).substring(function.span.start, function.span.end))))
      case ProgramEntryPoint.Java.Class(className) => at(Mode.Class, JavaUmlDiagram(state).key(className))
      case ProgramEntryPoint.Java.Whole => CodeComponentNavigation.Position(Mode.Program, None)
    }
  }

  override def functionEditor(logger: Logger, state: Var[ProgrammingStateJavaStructured], loading: Signal[String],
      config: Var[CodeMirrorEditorConfig], diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]]): FragmentCodeEditor[ProgrammingStateJavaStructured, Function] =
    JavaFunctionEditor(logger, state, loading, config, diagnostics)
  override def classEditor(logger: Logger, state: Var[ProgrammingStateJavaStructured], loading: Signal[String],
      config: Var[CodeMirrorEditorConfig], diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]]): FragmentCodeEditor[ProgrammingStateJavaStructured, BeEntityName] =
    JavaClassEditor(logger, state, loading, config, diagnostics)

  override def function(state: ProgrammingStateJavaStructured, key: UmlEntityKey): Option[Function] = {
    val classes = JavaUmlDiagram(state)
    for className <- classes.sourceKey(key); entity <- classes.entity(key); function <- JavaFunctionEditor.find(state, className, entity.fullCode)
    yield function
  }

  override def functionKey(state: ProgrammingStateJavaStructured, function: Function): Option[UmlEntityKey] = {
    val code = state.definedClasses.get(function.className).filter(_.length >= function.method.span.end).map(function.method.span.text)
    code.flatMap(found => JavaUmlDiagram(state).key(function.className, Some(found)))
  }

  override def structure(state: Var[ProgrammingStateJavaStructured], reveal: Observer[UmlEntityKey],
      removingShown: Signal[Boolean]): UmlStructure =
    JavaStructureDialog(state, dialogLabels, reveal, removingShown)
}

object JavaComponentLanguage {
  val forEvaTab: EvaEditorTab = CodeComponentEditor.evaTab(Java, " eva-editor--java",
    answer => ProgrammingStateView(answer, inactive = ProgrammingStateJavaStructured(Map.empty, Set.empty)) {
      // A saved answer may still hold a library class verbatim; the editor shows it as the dependency it is.
      case value: ProgrammingStateJavaStructured => value.toJavaStructured
    }((_, value) => value),
    context => JavaComponentLanguage(context.labels.java))
}
