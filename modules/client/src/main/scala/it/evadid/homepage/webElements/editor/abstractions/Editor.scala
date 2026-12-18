package it.evadid.homepage.webElements.editor.abstractions

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.HtmlTabElement

/** An editor of an answer of type `T`, bound to `answer` (an `InteractionSignals` Var view in a workbook) and complete
  * on its own: it needs no exercise and no side panel ([[docs/editor-architecture.md]]). What the task shows beside it
  * (instruction, previews, hints, checks) comes from its owner, never from the editor.
  */
trait Editor[T] extends HtmlAppElement {

  def answer: Var[T]

  /** The editor's own side tabs, such as Eva's console; none by default. A configurable editor's settings tab is
    * [[ConfigurableEditor.configTab]].
    */
  def sideTabs: Seq[HtmlTabElement[Any]] = Nil

  /** Keys of side tabs ([[HtmlTabElement.tabKey]]) the editor asks its owner to show, e.g. after a user action. */
  def sideTabRequests: EventStream[String] = EventStream.empty

  /** Whether the editor shows its answer's history ([[it.evadid.homepage.webElements.editor.AnswerHistory]]) itself,
    * as Eva does in its toolbar; its owner then shows none.
    */
  def showsHistory: Boolean = false
}

/** An editor with settings the learner or teacher changes while it is open (E3); everything fixed for its lifetime is
  * a constructor parameter instead. Its settings show in `configTab`.
  */
trait ConfigurableEditor[T, C] extends Editor[T] {

  def config: Var[C]

  def configTab: HtmlTabElement[Any]
}

object Editor {

  /** All tabs `editor` brings to a side panel, in their order: a configurable editor's settings first, then its own
    * [[Editor.sideTabs]].
    */
  def tabsOf(editor: Editor[?]): Seq[HtmlTabElement[Any]] = editor match {
    case configurable: ConfigurableEditor[?, ?] => configurable.configTab +: configurable.sideTabs
    case simple => simple.sideTabs
  }
}
