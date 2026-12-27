package it.evadid.homepage.webElements.editor.code.component

import it.evadid.vm.editing.commits.CodeComponentEditorState
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.{StructurePath, StructureType}

import com.raquo.laminar.api.L.*
import it.evadid.vm.uml.{UmlClass, UmlEntityKey}
import it.evadid.homepage.webElements.editor.config.CodeMirrorEditorConfig
import it.evadid.core.util.logging.Logger
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.state.ProgrammingStateTextBased

/** What [[CodeComponentEditor]] needs to know about one language's structured answer: its entry point, headings, how its
  * sources divide into owners ([[OwnerSources]]) and the dialogs that add classes and members. The class diagram is the shown program's
  * ([[CodeComponentEditorState.diagram]]) in every language.
  */
trait CodeComponentLanguage {
  def sources: OwnerSources

  def labels: CodeComponentLabels

  /** The editor's CSS modifier class. */
  def css: String

  /** Where the program starts, in the mode that shows it. */
  def entryPoint(state: CodeComponentEditorState): CodeComponentNavigation.Position

  /** The heading of the class `key` in the class editor; `moduleCode` when its box is a module's code (Python's). */
  def heading(key: UmlEntityKey, moduleCode: Boolean): String

  /** The dialogs adding to `state`; an added entry is shown through `reveal`. Their buttons removing entries are
    * offered only while `removingShown` holds. A language whose classes each have a module of their own (Java) adds a
    * class through `addModule` (its name and text; whether it was added), the editor's request to its commits.
    */
  def structure(state: Var[CodeComponentEditorState], reveal: Observer[UmlEntityKey], removingShown: Signal[Boolean],
      addModule: (String, String) => Boolean): CodeComponentLanguage.Structure
}

object CodeComponentLanguage {
  /** The entry a structure edit of `module` shows: the added function, or else the class of the definition at `path` (an
    * attribute stays unselected, as choosing it opens its dialog again).
    */
  def shownAfterEdit(module: ProgrammingStateTextBased.SingleModule, path: StructurePath): Option[UmlEntityKey] = {
    val shown = if path.definitions.lastOption.exists(_.typeToDefine == StructureType.Variable) then StructurePath(path.definitions.init) else path
    ProgrammingStateConverter.umlDiagram(module.state).entityOf(shown)
  }

  /** The program `state` shows, for the structure dialogs: what they write becomes the shown owners (drafts). */
  def shownProgram(state: Var[CodeComponentEditorState]): Var[ProgrammingStateTextBased.SingleModule] =
    state.zoomLazy(_.program)((current, shown) => current.withProgram(shown))

  /** A button of the class diagram. */
  final case class Action(label: Signal[String], run: () => Unit)

  /** A language's dialogs and the diagram buttons opening them. */
  trait Structure {
    /** The open dialog, if any. */
    def dialog: Modifier[HtmlElement]

    /** The button adding a class; none where classes are added as text (Arduino C's structs). */
    def addClass: Option[Action]

    /** The buttons adding members to the program's class `umlClass`. */
    def addMembers(umlClass: UmlClass): Seq[Action]

    /** The buttons changing the selected function `key` of `umlClass` (removing it); shown with the adding buttons. */
    def functionActions(umlClass: UmlClass, key: UmlEntityKey): Seq[Action] = Nil

    /** Called when the attribute `name` of the class stored under `className` is chosen. */
    def chooseAttribute(className: BeEntityName, name: String): Unit = ()
  }
}
