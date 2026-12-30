package it.evadid.homepage.webElements.editor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{HtmlTabElement, HtmlTabbedElement}
import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.homepage.webElements.editor.code.eva.EditorAppearance

/** A fullscreen editor beside its side panel ([[docs/architecture/editor-architecture.md]]): one row of tabs, first the
  * `task` (such as a workbook task's instruction), then the task's tabs (`taskTabs`, such as a workbook interaction's
  * checks and hints), then the editor's own ([[Editor.sideTabs]], e.g. Eva's console), last the user's editor
  * `settings`. It knows no workbook: without tabs it shows the editor alone. The first tab after the task is selected
  * initially, the task without others and the settings only without any other; the editor's `sideTabRequests` select
  * others; only the selected tab's content exists. The panel is an editor shell in the
  * editor's light or dark theme, so the task, feedback and the editor's tabs look like part of the editor. `history`,
  * the answer's history buttons ([[AnswerHistory]], E5), ends the tabs' row; without a task, task tabs or settings it
  * stands above the editor.
  */
final case class EditorShell(editor: Editor[?], task: Option[HtmlTabElement[Any]], taskTabs: Seq[HtmlTabElement[Any]],
    settings: Option[HtmlTabElement[Any]], tabsLabel: Signal[String],
    history: Option[Element]) extends HtmlAppElement {
  private val beside: Signal[Seq[HtmlTabElement[Any]]] = editor.sideTabs.map(taskTabs ++ _)

  private val tabs: Signal[Seq[HtmlTabElement[Any]]] = beside.map(task.toSeq ++ _ ++ settings)

  /** The tabs that are there whatever the editor shows. */
  private val fixed: Seq[HtmlTabElement[Any]] = task.toSeq ++ taskTabs ++ settings

  /** The tab chosen last; while it is not among the tabs (none yet, or the editor no longer shows it), the first
    * after the task is selected, else the task, else the settings.
    */
  private val chosen = Var(Option.empty[HtmlTabElement[Any]])

  private val selected: Signal[Option[HtmlTabElement[Any]]] = chosen.signal.combineWith(beside).map((choice, others) =>
    choice.filter(tab => (task.toSeq ++ others ++ settings).contains(tab)).orElse(others.headOption).orElse(task).orElse(settings))

  private val appearance = EditorAppearance()

  private lazy val tabbed: HtmlTabbedElement[Unit, HtmlTabElement[Any]] =
    HtmlTabbedElement(tabs, (), selected, tab => chosen.set(Some(tab)), tabsLabel)

  /** The side panel: the tabs; hidden while there are none. */
  def sidePanel: Element = div(cls := "editor-side-panel editor-appearance",
    hidden <-- tabs.map(_.isEmpty),
    dataAttr("editor-theme") <-- appearance.theme,
    editor.sideTabRequests.withCurrentValueOf(tabs).map((key, all) => all.find(_.tabKey == key)).collect { case Some(tab) => Some(tab) } --> chosen.writer,
    onMountCallback(context => appearance.watch(context.owner)),
    tabbed.element(header = if fixed.isEmpty then Nil else history.toSeq, root = Seq(cls := "editor-side-panel__tabs")))

  override def getDomElement(): Element =
    div(cls := "editor-with-side-panel",
      Option.when(fixed.isEmpty)(history.map(div(cls := "editor-shell__history", _))).flatten,
      div(cls := "fullscreen-editor", editor.getDomElement()),
      sidePanel)

  override def dismissOnOutsideClick: Boolean = editor.dismissOnOutsideClick
}
