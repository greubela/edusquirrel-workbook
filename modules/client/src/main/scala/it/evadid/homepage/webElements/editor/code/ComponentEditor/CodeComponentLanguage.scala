package it.evadid.homepage.webElements.editor.code.ComponentEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.uml.{UmlClass, UmlClassDiagram, UmlEntityKey}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.code.ComponentEditor.{FragmentCodeEditor, FragmentSource}
import it.evadid.homepage.webElements.editor.config.CodeMirrorEditorConfig
import it.evadid.util.logging.Logger
import it.evadid.vm.code.defining.{BeDependency, BeUnknownDependency}
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation

/** What [[CodeComponentEditor]] needs to know about one language's structured answer `S`: its class diagram, its
  * entry point, its class and function editors and the dialogs that add classes and members.
  */
trait CodeComponentLanguage[S] {
  /** Identifies a function for the function editor. */
  type Function

  def sources: FragmentSource[S]
  def labels: CodeComponentLabels
  /** The editor's CSS modifier class. */
  def css: String

  def diagram(state: S): UmlClassDiagram
  /** Read-only boxes of what the program uses without defining it: its `libraries` and its unknown dependency. */
  def external(libraries: Seq[BeDependency], unknown: Option[BeUnknownDependency]): UmlClassDiagram
  /** Where the program starts, in the mode that shows it. */
  def entryPoint(state: S): CodeComponentNavigation.Position
  /** The whole program's edited `source` as the `current` answer's next state: read like raw text, keeping the answer's
    * meta information (its libraries).
    */
  def parse(source: String, current: S): S
  /** The heading of the entry `key` in the function editor (`ofFunction`) or the class editor. */
  def heading(key: UmlEntityKey, ofFunction: Boolean): String

  def functionEditor(logger: Logger, state: Var[S], loading: Signal[String], config: Var[CodeMirrorEditorConfig],
      diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]]): FragmentCodeEditor[S, Function]
  def classEditor(logger: Logger, state: Var[S], loading: Signal[String], config: Var[CodeMirrorEditorConfig],
      diagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]]): FragmentCodeEditor[S, BeEntityName]

  /** The function of the diagram entry `key` in `state`. */
  def function(state: S, key: UmlEntityKey): Option[Function]
  /** The diagram entry of `function`, as edited into `state`. */
  def functionKey(state: S, function: Function): Option[UmlEntityKey]

  /** The dialogs adding to `state`; an added entry is shown through `reveal`. Their buttons removing entries are
    * offered only while `removingShown` holds.
    */
  def structure(state: Var[S], reveal: Observer[UmlEntityKey], removingShown: Signal[Boolean]): CodeComponentLanguage.Structure
}

object CodeComponentLanguage {
  /** The program `state` shows, for the structure dialogs: what they write becomes the shown owners (drafts). */
  def shownProgram(state: Var[CodeComponentEditorState]): Var[ProgrammingStateInternalRepresentation] =
    state.zoomLazy(_.program)((current, shown) => current.withProgram(shown))

  /** A button of the class diagram. */
  final case class Action(label: Signal[String], run: () => Unit)

  /** A language's dialogs and the diagram buttons opening them. */
  trait Structure {
    /** The open dialog, if any. */
    def dialog: Modifier[HtmlElement]
    def addClass: Action
    /** The buttons adding members to the program's class `umlClass`. */
    def addMembers(umlClass: UmlClass): Seq[Action]
    /** The buttons changing the selected function `key` of `umlClass` (removing it); shown with the adding buttons. */
    def functionActions(umlClass: UmlClass, key: UmlEntityKey): Seq[Action] = Nil
    /** Called when the attribute `name` of the class stored under `className` is chosen. */
    def chooseAttribute(className: BeEntityName, name: String): Unit = ()
  }
}
