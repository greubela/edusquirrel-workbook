package it.evadid.homepage.webElements.editor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{HtmlTabElement, HtmlTabbedElement}
import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.homepage.webElements.editor.code.eva.EditorAppearance

/** A fullscreen editor beside its side panel ([[docs/architecture/editor-architecture.md]]): on top the `task` (such as a
  * workbook task's instruction), below it one row of tabs from two sources, first the task's (`taskTabs`, such as a
  * workbook interaction's checks and hints), then the editor's own ([[Editor.sideTabs]], e.g. Eva's console), last the
  * user's editor `settings`. It knows no workbook: without task and tabs it shows the editor alone. The first tab is selected initially, the editor's
  * `sideTabRequests` select others; only the selected tab's content exists. The panel is an editor shell in the
  * editor's light or dark theme, so the task, feedback and the editor's tabs look like part of the editor. `history`,
  * the answer's history buttons ([[AnswerHistory]], E5), ends the tabs' row; without tabs it stands above the editor.
  */
final case class EditorShell(editor: Editor[?], task: Option[Element], taskTabs: Seq[HtmlTabElement[Any]],
    settings: Option[HtmlTabElement[Any]], tabsLabel: Signal[String],
    history: Option[Element]) extends HtmlAppElement {
  private val tabs: Seq[HtmlTabElement[Any]] = taskTabs ++ editor.sideTabs ++ settings

  private val chosen = Var(tabs.headOption)

  private val appearance = EditorAppearance()

  private lazy val tabbed: HtmlTabbedElement[Unit, HtmlTabElement[Any]] =
    HtmlTabbedElement(Val(tabs), (), chosen.signal, tab => chosen.set(Some(tab)), tabsLabel)

  /** The side panel: the task above the tabs; none without either. */
  def sidePanel: Option[Element] = Option.when(tabs.nonEmpty || task.nonEmpty)(div(cls := "editor-side-panel editor-appearance",
    dataAttr("editor-theme") <-- appearance.theme,
    editor.sideTabRequests.map(key => tabs.find(_.tabKey == key)).collect { case Some(tab) => Some(tab) } --> chosen.writer,
    onMountCallback(context => appearance.watch(context.owner)),
    task.map(div(cls := "editor-side-panel__task", _)),
    Option.when(tabs.nonEmpty)(tabbed.element(header = history.toSeq, root = Seq(cls := "editor-side-panel__tabs")))))

  override def getDomElement(): Element =
    div(cls := "editor-with-side-panel",
      Option.when(tabs.isEmpty)(history.map(div(cls := "editor-shell__history", _))).flatten,
      div(cls := "fullscreen-editor", editor.getDomElement()),
      sidePanel)

  override def dismissOnOutsideClick: Boolean = editor.dismissOnOutsideClick
}
