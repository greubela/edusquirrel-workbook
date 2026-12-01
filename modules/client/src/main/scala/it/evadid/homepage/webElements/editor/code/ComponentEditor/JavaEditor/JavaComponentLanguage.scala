package it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor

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
import it.evadid.vm.editing.{BeFocus, ProgramEntryPoint}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.BeProgram
import it.evadid.vm.code.defining.BeDefineFunction
import it.evadid.vm.parsing.source.JavaFunctionParsed
import it.evadid.vm.structure.{BeUmlDiagram, JavaLibraryClasses}
import scala.util.Try
import it.evadid.workbook.interactions.programming.state.{ProgrammingStateBeExpression, ProgrammingStateJavaStructured}

/** Java in a [[CodeComponentEditor]]: the program's classes, methods edited in a [[JavaFunctionEditor]] and classes
  * in a [[JavaClassEditor]]. Diagram entries are located through the program's expression: a method entry's definition
  * leads to the declaration it was read from; the program box is the class holding module code and `main`.
  */
final class JavaComponentLanguage(editorLabels: JavaEditorLabels) extends CodeComponentLanguage[ProgrammingStateJavaStructured] {
  override type Function = JavaFunctionEditor.Function
  override def sources: FragmentSource[ProgrammingStateJavaStructured] = FragmentSource.java
  override def labels: CodeComponentLabels = editorLabels.component
  override def css: String = "java-component-editor"

  override def external(libraries: Seq[BeDependency], unknown: Option[BeUnknownDependency]): UmlClassDiagram =
    JavaLibraryClasses(libraries, unknown)
  override def parse(source: String, current: ProgrammingStateJavaStructured): ProgrammingStateJavaStructured = current.withSource(source)
  override def heading(state: ProgrammingStateJavaStructured, key: UmlEntityKey, ofFunction: Boolean): String = {
    val owner = className(state, key).fold(key.className)(_.spelling())
    if ofFunction then key.member.fold("")(member => s"$owner.${member.name}") else s"class $owner"
  }

  /** Where the program starts ([[ProgramEntryPoint.java]]): its `main` method, else its main class. */
  override def entryPoint(state: ProgrammingStateJavaStructured): CodeComponentNavigation.Position = {
    def at(mode: Mode, key: Option[UmlEntityKey]) =
      key.fold(CodeComponentNavigation.Position(Mode.Program, None))(found => CodeComponentNavigation.Position(mode, Some(found)))
    ProgramEntryPoint.java(state) match {
      case ProgramEntryPoint.Java.Method(className, method) => at(Mode.Function, functionKey(state, JavaFunctionEditor.Function(className, method)))
      case ProgramEntryPoint.Java.Class(className) => at(Mode.Class, classKey(state, className))
      case ProgramEntryPoint.Java.Whole => CodeComponentNavigation.Position(Mode.Program, None)
    }
  }

  override def functionEditor(logger: Logger, state: Var[ProgrammingStateJavaStructured], loading: Signal[String],
      config: Var[CodeMirrorEditorConfig], diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]]): FragmentCodeEditor[ProgrammingStateJavaStructured, Function] =
    JavaFunctionEditor(logger, state, loading, config, diagnostics)
  override def classEditor(logger: Logger, state: Var[ProgrammingStateJavaStructured], loading: Signal[String],
      config: Var[CodeMirrorEditorConfig], diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]]): FragmentCodeEditor[ProgrammingStateJavaStructured, BeEntityName] =
    JavaClassEditor(logger, state, loading, config, diagnostics)

  private def program(state: ProgrammingStateJavaStructured): Option[BeProgram] = Try(BeProgram(state.toBeExpression.expression)).toOption

  /** The stored class whose source declares the class `name`. */
  private def stored(state: ProgrammingStateJavaStructured, name: String): Option[BeEntityName] =
    state.definedClasses.keys.find(_.universalInterpretation() == BeEntityName.fromCodeString(name).universalInterpretation())

  /** The source function the program's `definition` was read from. */
  private def declaration(state: ProgrammingStateJavaStructured, definition: BeDefineFunction): Option[JavaFunctionParsed] =
    state.derivations.javaFunctions.find(_.definition.exists(_ eq definition))

  /** The diagram entry of the stored class `className`: its box, or the program box of module code. */
  private def classKey(state: ProgrammingStateJavaStructured, className: BeEntityName): Option[UmlEntityKey] =
    program(state).map(BeUmlDiagram(_)).flatMap { diagram =>
      diagram.classes.find(box => stored(state, box.name).contains(className)).map(_.key)
        .orElse(diagram.classes.find(_.name == BeUmlDiagram.programBox).map(_.key).filter(_ => moduleClass(state).contains(className)))
    }

  /** The stored class holding the program's module code and `main`: the class of a module function's declaration. */
  private def moduleClass(state: ProgrammingStateJavaStructured): Option[BeEntityName] =
    program(state).toSeq.flatMap(found => BeUmlDiagram.entries(found).collect { case (key, _) if key.className == BeUmlDiagram.programBox => key }
      .flatMap(key => BeUmlDiagram.definition(found, key)).flatMap(declaration(state, _))).headOption
      .flatMap(parsed => stored(state, parsed.structured.className))
      .orElse(ProgramEntryPoint.java(state) match {
        case ProgramEntryPoint.Java.Method(className, _) => Some(className)
        case ProgramEntryPoint.Java.Class(className) => Some(className)
        case ProgramEntryPoint.Java.Whole => None
      })

  override def className(state: ProgrammingStateJavaStructured, key: UmlEntityKey): Option[BeEntityName] =
    if key.className == BeUmlDiagram.programBox then moduleClass(state) else stored(state, key.className)

  /** The entry method, `main`, which the diagram shows as the program's `main` while the program has no entry function
    * (an empty `main` starts nothing).
    */
  private def entryMethod(state: ProgrammingStateJavaStructured): Option[Function] = ProgramEntryPoint.java(state) match {
    case ProgramEntryPoint.Java.Method(className, method) => Some(JavaFunctionEditor.Function(className, method))
    case _ => None
  }

  override def function(state: ProgrammingStateJavaStructured, key: UmlEntityKey): Option[Function] =
    program(state).flatMap(found => BeUmlDiagram.focus(found, key) match {
      case Some(BeFocus.Main) => entryMethod(state)
      case _ => for {
        definition <- BeUmlDiagram.definition(found, key)
        parsed <- declaration(state, definition)
        className <- stored(state, parsed.structured.className)
        function <- JavaFunctionEditor.find(state, className, parsed.structured.code)
      } yield function
    })

  override def functionKey(state: ProgrammingStateJavaStructured, function: Function): Option[UmlEntityKey] = {
    val code = state.definedClasses.get(function.className).filter(_.length >= function.method.span.end).map(function.method.span.text)
    for {
      written <- code
      found <- program(state)
      parsed <- state.derivations.javaFunctions.find(parsed => stored(state, parsed.structured.className).contains(function.className) &&
        parsed.structured.code.trim == written.trim)
      key <- parsed.definition.fold(Option.when(entryMethod(state).exists(entry => entry.className == function.className &&
        entry.method.code.trim == written.trim))(BeUmlDiagram.key(found, BeFocus.Main)).flatten)(BeUmlDiagram.keyOf(found, _))
    } yield key
  }

  override def fromExpression(program: ProgrammingStateBeExpression): ProgrammingStateJavaStructured = ProgrammingStateJavaStructured.of(program)
}

object JavaComponentLanguage {
  val forEvaTab: EvaEditorTab = CodeComponentEditor.evaTab(Java, " eva-editor--java",
    answer => ProgrammingStateView(answer, inactive = ProgrammingStateJavaStructured.empty) {
      // A saved answer may still hold a library class verbatim; the editor shows it as the dependency it is.
      case value: ProgrammingStateJavaStructured => value.toJavaStructured
    }((_, value) => value),
    context => JavaComponentLanguage(context.labels.java))
}
