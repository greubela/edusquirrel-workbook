package it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.uml.{UmlClassDiagram, UmlEntityKey}
import it.evadid.homepage.webElements.editor.code.EvaEditor.ProgrammingStateView
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaEditorTab
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{CodeComponentEditor, CodeComponentLabels, CodeComponentLanguage, CodeComponentNavigation}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{FragmentCodeEditor, FragmentSource}
import it.evadid.homepage.webElements.editor.config.{CodeMirrorEditorConfig, FractionalEditorMode as Mode}
import it.evadid.util.logging.Logger
import it.evadid.vm.code.defining.{BeDependency, BeUnknownDependency}
import it.evadid.vm.editing.{BeFocus, ProgramEntryPoint, PythonMethodEditing}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.BeProgram
import it.evadid.vm.parsing.source.PythonFunctionParsed
import it.evadid.vm.structure.{BeUmlDiagram, PythonLibraryClasses}
import scala.util.Try
import it.evadid.workbook.interactions.programming.state.{ProgrammingStateBeExpression, ProgrammingStatePythonStructured}

/** Python in a [[CodeComponentEditor]]: its module (`__main__`, the diagram's program box) and classes, functions
  * edited in a [[PythonFunctionEditor]] and the module and classes in a [[PythonClassEditor]]. A function entry's
  * definition leads to the declaration it was read from, so a private `__name` is the entry `name`.
  */
final class PythonComponentLanguage(editorLabels: PythonEditorLabels) extends CodeComponentLanguage[ProgrammingStatePythonStructured] {
  import PythonComponentLanguage.module
  override type Function = PythonFunctionEditor.Function
  override def sources: FragmentSource[ProgrammingStatePythonStructured] = FragmentSource.python
  override def labels: CodeComponentLabels = editorLabels.component
  override def css: String = "python-component-editor"

  override def external(libraries: Seq[BeDependency], unknown: Option[BeUnknownDependency]): UmlClassDiagram =
    PythonLibraryClasses(libraries, unknown)
  override def parse(source: String, current: ProgrammingStatePythonStructured): ProgrammingStatePythonStructured =
    ProgrammingStatePythonStructured.fromRaw(source, current.availableDependencies)
  /** The module's functions are shown by their name, the module itself by its name (`__main__`). */
  override def heading(state: ProgrammingStatePythonStructured, key: UmlEntityKey, ofFunction: Boolean): String = {
    val owner = className(state, key).fold(key.className)(_.spelling())
    val written = function(state, key).fold(key.member.fold("")(_.name))(_.name)
    if ofFunction && key.member.nonEmpty then (if className(state, key).contains(module) then written else s"$owner.$written")
    else if className(state, key).contains(module) then owner else s"class $owner"
  }

  /** Where the program starts ([[ProgramEntryPoint.python]]): its `main` function or its class's started `main`, else the whole program. */
  override def entryPoint(state: ProgrammingStatePythonStructured): CodeComponentNavigation.Position =
    entryFunction(state).flatMap(functionKey(state, _)).fold(CodeComponentNavigation.Position(Mode.Program, classKey(state, module)))(key =>
      CodeComponentNavigation.Position(Mode.Function, Some(key)))

  /** The function the program starts with: `main`, or its class's started `main`. The diagram shows an empty one, which
    * starts nothing, as the program's `main`.
    */
  private def entryFunction(state: ProgrammingStatePythonStructured): Option[Function] = ProgramEntryPoint.python(state) match {
    case ProgramEntryPoint.Python.Function(function) => Some(PythonFunctionEditor.Function(module, function.name, 0))
    case ProgramEntryPoint.Python.Method(className, function) => Some(PythonFunctionEditor.Function(className, function.name, 0))
    case ProgramEntryPoint.Python.Module => None
  }

  override def functionEditor(logger: Logger, state: Var[ProgrammingStatePythonStructured], loading: Signal[String],
      config: Var[CodeMirrorEditorConfig], diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]]): FragmentCodeEditor[ProgrammingStatePythonStructured, Function] =
    PythonFunctionEditor(logger, state, loading, config, diagnostics)
  override def classEditor(logger: Logger, state: Var[ProgrammingStatePythonStructured], loading: Signal[String],
      config: Var[CodeMirrorEditorConfig], diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]]): FragmentCodeEditor[ProgrammingStatePythonStructured, BeEntityName] =
    PythonClassEditor(logger, state, loading, config, diagnostics)

  private def program(state: ProgrammingStatePythonStructured): Option[BeProgram] = Try(BeProgram(state.toBeExpression.expression)).toOption

  /** The module, or the stored class named `owner`. */
  private def stored(state: ProgrammingStatePythonStructured, owner: Option[String]): Option[BeEntityName] =
    owner.fold(Some(module))(name => state.definedClasses.keys.find(_.universalInterpretation() == BeEntityName.fromCodeString(name).universalInterpretation()))

  /** Each declared function as the function editor's [[PythonFunctionEditor.Function]]: overloads of a name in one
    * module or class numbered by occurrence.
    */
  private def declared(state: ProgrammingStatePythonStructured): Vector[(PythonFunctionParsed, Option[PythonFunctionEditor.Function])] = {
    val functions = state.derivations.pythonFunctions
    functions.zipWithIndex.map { (parsed, index) =>
      val function = parsed.structured
      val occurrence = functions.take(index).count(earlier => earlier.structured.owner == function.owner &&
        earlier.structured.name == function.name && earlier.structured.indent == function.indent)
      parsed -> stored(state, function.owner).map(PythonFunctionEditor.Function(_, function.name, occurrence))
    }
  }

  /** The diagram entry of the module or stored class `owner`: the program box, or the class's box. */
  private def classKey(state: ProgrammingStatePythonStructured, owner: BeEntityName): Option[UmlEntityKey] =
    program(state).map(BeUmlDiagram(_)).flatMap(_.classes.find(box => className(state, box.key).contains(owner)).map(_.key))

  override def className(state: ProgrammingStatePythonStructured, key: UmlEntityKey): Option[BeEntityName] =
    if key.className == BeUmlDiagram.programBox then Some(module) else stored(state, Some(key.className))

  override def function(state: ProgrammingStatePythonStructured, key: UmlEntityKey): Option[Function] =
    program(state).flatMap(found => BeUmlDiagram.focus(found, key) match {
      case Some(BeFocus.Main) => entryFunction(state)
      case _ => for {
        definition <- BeUmlDiagram.definition(found, key)
        function <- declared(state).collectFirst { case (parsed, function) if parsed.definition.exists(_ eq definition) => function }.flatten
      } yield function
    })

  override def functionKey(state: ProgrammingStatePythonStructured, function: Function): Option[UmlEntityKey] =
    program(state).flatMap(found => declared(state).collectFirst { case (parsed, Some(`function`)) => parsed.definition }.flatten
      .fold(Option.when(entryFunction(state).contains(function))(BeUmlDiagram.key(found, BeFocus.Main)).flatten)(BeUmlDiagram.keyOf(found, _)))

  override def fromExpression(program: ProgrammingStateBeExpression): ProgrammingStatePythonStructured = ProgrammingStatePythonStructured.of(program)
}

object PythonComponentLanguage {
  /** The stored module code, `__main__`. */
  private val module: BeEntityName = PythonMethodEditing.module

  val forEvaTab: EvaEditorTab = CodeComponentEditor.evaTab(Python, "",
    answer => ProgrammingStateView(answer, inactive = ProgrammingStatePythonStructured.fromRaw("")) {
      case value: ProgrammingStatePythonStructured => value
    }((_, value) => value),
    context => PythonComponentLanguage(context.labels.python))
}
