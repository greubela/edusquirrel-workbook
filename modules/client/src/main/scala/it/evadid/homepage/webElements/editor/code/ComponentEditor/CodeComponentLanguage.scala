package it.evadid.homepage.webElements.editor.code.ComponentEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.uml.{UmlClassDiagram, UmlEntityKey}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{FragmentCodeEditor, FragmentSource}
import it.evadid.homepage.webElements.editor.config.CodeMirrorEditorConfig
import it.evadid.util.logging.Logger
import it.evadid.vm.code.defining.{BeDependency, BeUnknownDependency}
import it.evadid.vm.naming.BeEntityName

/** What [[CodeComponentEditor]] needs to know about one language's structured answer `S`: where the entries of the
  * program's class diagram ([[it.evadid.vm.structure.BeUmlDiagram]], from its expression) are declared, its entry point,
  * its editors and its converter from the expression. A function entry is declared where the source function its
  * definition was read from is ([[it.evadid.vm.conversion.ProgrammingStateDerivations.javaFunctions]]).
  */
trait CodeComponentLanguage[S] {
  /** Identifies a function for the function editor. */
  type Function

  def sources: FragmentSource[S]
  def labels: CodeComponentLabels
  /** The editor's CSS modifier class. */
  def css: String

  /** Read-only boxes of what the program uses without defining it: its `libraries` and its unknown dependency. */
  def external(libraries: Seq[BeDependency], unknown: Option[BeUnknownDependency]): UmlClassDiagram
  /** Where the program starts, in the mode that shows it, as a diagram entry. */
  def entryPoint(state: S): CodeComponentNavigation.Position
  /** The whole program's edited `source` as the `current` answer's next state: read like raw text, keeping the answer's
    * meta information (its libraries; Java's `mainIsModule`).
    */
  def parse(source: String, current: S): S
  /** The heading of the diagram entry `key` in the function editor (`ofFunction`) or the class editor. */
  def heading(state: S, key: UmlEntityKey, ofFunction: Boolean): String

  def functionEditor(logger: Logger, state: Var[S], loading: Signal[String], config: Var[CodeMirrorEditorConfig],
      diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]]): FragmentCodeEditor[S, Function]
  def classEditor(logger: Logger, state: Var[S], loading: Signal[String], config: Var[CodeMirrorEditorConfig],
      diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]]): FragmentCodeEditor[S, BeEntityName]

  /** The stored class (or Python's module) the class editor shows for the diagram entry `key`; none for what the
    * program does not declare.
    */
  def className(state: S, key: UmlEntityKey): Option[BeEntityName]
  /** The source function of the diagram's function entry `key` in `state`. */
  def function(state: S, key: UmlEntityKey): Option[Function]
  /** The diagram entry of `function`, as edited into `state`. */
  def functionKey(state: S, function: Function): Option[UmlEntityKey]

  /** Converter 3 of the language: the program as this language's state, with the meta information it implies. Class
    * diagram edits are made on the program's expression and written back with it.
    */
  def fromExpression(program: ProgrammingStateBeExpression): S
}
