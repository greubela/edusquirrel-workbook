package it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor

import it.evadid.vm.conversion.ProgrammingStateConverter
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
import it.evadid.vm.editing.text.{ProgramEntryPoint, PythonMethodEditing}
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation

/** Python in a [[CodeComponentEditor]]: its module (`__main__`) and classes, functions edited in a
  * [[PythonFunctionEditor]], the module and classes in a [[PythonClassEditor]], and the [[PythonStructureDialog]].
  */
final class PythonComponentLanguage(dialogLabels: PythonEditorLabels) extends CodeComponentLanguage[ProgrammingStateInternalRepresentation] {
  import PythonComponentLanguage.module
  override type Function = PythonFunctionEditor.Function
  override def sources: FragmentSource[ProgrammingStateInternalRepresentation] = FragmentSource.python
  override def labels: CodeComponentLabels = dialogLabels.component
  override def css: String = "python-component-editor"

  override def diagram(state: ProgrammingStateInternalRepresentation): UmlClassDiagram = ProgrammingStateConverter.umlDiagram(state)
  override def external(libraries: Seq[BeDependency], unknown: Option[BeUnknownDependency]): UmlClassDiagram =
    ProgrammingStateConverter.externalUmlDiagram(Python, libraries, unknown)
  override def parse(source: String, current: ProgrammingStateInternalRepresentation): ProgrammingStateInternalRepresentation =
    ProgrammingStateInternalRepresentation.fromRaw(source, Python, current.availableDependencies)
  /** The module's functions are shown by their name, the module itself by its diagram name. */
  override def heading(key: UmlEntityKey, ofFunction: Boolean): String = (ofFunction, key.member) match {
    case (true, Some(member)) => if key.className == module.className then member.name else s"${key.className}.${member.name}"
    case _ => if key.className == module.className then key.className else s"class ${key.className}"
  }

  /** Where the program starts ([[ProgramEntryPoint.python]]): its `main` function or its class's started `main`, else the whole program. */
  override def entryPoint(state: ProgrammingStateInternalRepresentation): CodeComponentNavigation.Position =
    ProgramEntryPoint.python(state) match {
      case ProgramEntryPoint.Python.Function(function) => ProgrammingStateConverter.umlDiagram(state).classes.find(_.key == module)
        .flatMap(_.functions.find(_.name == function.name)).map(_.key)
        .fold(CodeComponentNavigation.Position(Mode.Program, Some(module)))(key => CodeComponentNavigation.Position(Mode.Function, Some(key)))
      case ProgramEntryPoint.Python.Method(className, function) =>
        val owner = ProgrammingStateConverter.umlDiagram(state).classes.find(_.sourceKey == className)
        owner.flatMap(_.functions.find(_.name == function.name)).map(_.key)
          .fold(CodeComponentNavigation.Position(Mode.Program, Some(module)))(key => CodeComponentNavigation.Position(Mode.Function, Some(key)))
      case ProgramEntryPoint.Python.Module => CodeComponentNavigation.Position(Mode.Program, Some(module))
    }

  override def functionEditor(logger: Logger, state: Var[ProgrammingStateInternalRepresentation], loading: Signal[String],
      config: Var[CodeMirrorEditorConfig], diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]]): FragmentCodeEditor[ProgrammingStateInternalRepresentation, Function] =
    PythonFunctionEditor(logger, state, loading, config, diagnostics)
  override def classEditor(logger: Logger, state: Var[ProgrammingStateInternalRepresentation], loading: Signal[String],
      config: Var[CodeMirrorEditorConfig], diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]]): FragmentCodeEditor[ProgrammingStateInternalRepresentation, BeEntityName] =
    PythonClassEditor(logger, state, loading, config, diagnostics)

  override def function(state: ProgrammingStateInternalRepresentation, key: UmlEntityKey): Option[Function] =
    for owner <- ProgrammingStateConverter.umlDiagram(state).sourceKey(key); member <- key.member
    yield PythonFunctionEditor.Function(owner, member.name, member.occurrence)

  override def functionKey(state: ProgrammingStateInternalRepresentation, function: Function): Option[UmlEntityKey] =
    ProgrammingStateConverter.umlDiagram(state).classes.find(_.sourceKey == function.owner).flatMap(_.functions.map(_.key).find(_.member.exists(member =>
      member.name == function.name && member.occurrence == function.occurrence)))

  /** Python's dialogs only add entries. */
  override def structure(state: Var[ProgrammingStateInternalRepresentation], reveal: Observer[UmlEntityKey],
      removingShown: Signal[Boolean]): CodeComponentLanguage.Structure =
    PythonStructureDialog(state, dialogLabels, reveal)
}

object PythonComponentLanguage {
  /** The module's diagram entry. */
  private val module = UmlEntityKey(PythonMethodEditing.module.spelling(), None)

  val forEvaTab: EvaEditorTab = CodeComponentEditor.evaTab(Python, "",
    answer => ProgrammingStateView(answer, inactive = ProgrammingStateInternalRepresentation.fromRaw("", Python)) {
      case value: ProgrammingStateInternalRepresentation => value
    }((_, value) => value),
    context => PythonComponentLanguage(context.labels.python))
}
