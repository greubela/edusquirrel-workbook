package it.evadid.homepage.webElements.editor.controls

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.{HtmlTabElement, HtmlTabbedElement, UiIcon}
import it.evadid.homepage.webElements.editor.code.eva.EditorAppearance

/** The modes of an editor as tabs above its drawing area, in the same shell as Eva's language tabs: the editor's modes in the order of
  * their tabs, `first` (chosen at first) and the `others`, each with its `name` (the tab's id after `id`), `icon` and
  * `text`; `label` names the group. With `only`, just that mode is there. A single mode shows no tabs, as a single language does. The side tabs
  * ([[sideTabs]]) follow the chosen mode. Each editor brings its own modes and texts, e.g. the evacuation simulators'
  * [[it.evadid.workbook.content.SimulatorMode]].
  */
final class EditorModes[M](id: String, first: M, others: Seq[M], name: M => String, icon: M => UiIcon, text: M => Signal[String],
    label: Signal[String], only: Option[M] = None) {
  private val modes: Seq[M] = only.fold(first +: others)(Seq(_))

  private val current = Var(only.getOrElse(first))

  /** The chosen mode: at first the first one; the tabs choose it. */
  val chosen: StrictSignal[M] = current.signal

  /** The editor's drawing area, an editor shell as Eva's: the tabs of the modes above what `content` shows in the
    * chosen one, created when it is chosen, which scrolls below them. `binders` live as long as the area.
    */
  def area(binders: Modifier[HtmlElement]*)(content: M => Element): Element = {
    val tabs = modes.map(mode => mode -> HtmlTabElement.of(s"$id-mode-${name(mode)}", icon(mode), text(mode), () => content(mode)))
    HtmlTabbedElement[Any, HtmlTabElement[Any]](Val(tabs.map(_._2)), (), chosen.map(mode => tabs.collectFirst { case (`mode`, tab) => tab }),
      tab => tabs.collectFirst { case (mode, `tab`) => mode }.foreach(current.set), label)
      .element(root = Seq(cls := "editor-modes", EditorAppearance().shell) ++ binders, onlyWithChoice = true)
  }

  /** The side tabs of the chosen mode among `tabs`, each given with the mode it serves. */
  def sideTabs(tabs: (M, HtmlTabElement[Any])*): Signal[Seq[HtmlTabElement[Any]]] = {
    val available = tabs.filter((part, _) => modes.contains(part))
    chosen.map(mode => available.collect { case (part, tab) if part == mode => tab })
  }
}
