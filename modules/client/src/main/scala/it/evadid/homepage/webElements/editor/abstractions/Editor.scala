package it.evadid.homepage.webElements.editor.abstractions

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.HtmlTabElement

/** An editor of an answer of type `T`, bound to `answer` (an `InteractionSignals` Var view in a workbook) and complete
  * on its own: it needs no exercise and no side panel ([[docs/architecture/editor-architecture.md]]). What the task shows beside it
  * (instruction, previews, hints, checks) comes from its owner, never from the editor.
  */
trait Editor[T] extends HtmlAppElement {

  def answer: Var[T]

  /** The editor's own side tabs, such as Eva's console; none by default. They may change with what the editor shows,
    * such as the evacuation simulators' tabs with their mode. Settings that outlive the editor belong in the user's
    * settings page (`SettingsPage`), whose section of the editor's [[settings]] the shell's last tab shows
    * (`SettingsSideTab`).
    */
  def sideTabs: Signal[Seq[HtmlTabElement[Any]]] = Val(Nil)

  /** The user's settings the editor works with, which its owner shows in the Settings tab; none by default. */
  def settings: Option[EditorSettings] = None

  /** Keys of side tabs ([[HtmlTabElement.tabKey]]) the editor asks its owner to show, e.g. after a user action. */
  def sideTabRequests: EventStream[String] = EventStream.empty

  /** Whether the editor shows its answer's history ([[it.evadid.homepage.webElements.editor.AnswerHistory]]) itself,
    * as Eva does in its toolbar; its owner then shows none.
    */
  def showsHistory: Boolean = false
}
