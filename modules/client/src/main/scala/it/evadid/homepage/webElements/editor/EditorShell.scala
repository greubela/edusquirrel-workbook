package it.evadid.homepage.webElements.editor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{HtmlTabElement, HtmlTabbedElement}
import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.homepage.webElements.editor.code.EvaEditor.EditorAppearance

/** A fullscreen editor beside one column of side tabs from two sources ([[docs/editor-architecture.md]], E2): first
  * the task's (`taskTabs`, such as a workbook's grading tab with instruction, previews, hints and checks), then the
  * editor's own ([[Editor.tabsOf]]: a configurable editor's settings, then e.g. Eva's console). It knows no workbook:
  * without a task it shows only the editor's tabs, without any tab the editor alone. The first tab is selected
  * initially, the editor's `sideTabRequests` select others; only the selected tab's content exists. The panel is
  * an editor shell in the editor's light or dark theme, so the task, feedback and the editor's tabs look like part
  * of the editor. `history`, the answer's history buttons ([[AnswerHistory]], E5), ends the tabs' row; without tabs it
  * stands above the editor.
  */
final case class EditorShell(editor: Editor[?], taskTabs: Seq[HtmlTabElement[Any]], tabsLabel: Signal[String],
    history: Option[Element]) extends HtmlAppElement {
  private val tabs: Seq[HtmlTabElement[Any]] = taskTabs ++ Editor.tabsOf(editor)

  private val chosen = Var(tabs.headOption)

  private val appearance = EditorAppearance()

  lazy val sidePanel: HtmlTabbedElement[Unit, HtmlTabElement[Any]] =
    HtmlTabbedElement(Val(tabs), (), chosen.signal, tab => chosen.set(Some(tab)), tabsLabel)

  override def getDomElement(): Element =
    div(cls := "editor-with-side-panel",
      Option.when(tabs.isEmpty)(history.map(div(cls := "editor-shell__history", _))).flatten,
      div(cls := "fullscreen-editor", editor.getDomElement()),
      Option.when(tabs.nonEmpty)(sidePanel.element(header = history.toSeq, root = Seq(cls := "editor-side-panel editor-appearance",
        dataAttr("editor-theme") <-- appearance.theme,
        editor.sideTabRequests.map(key => tabs.find(_.tabKey == key)).collect { case Some(tab) => Some(tab) } --> chosen.writer,
        onMountCallback(context => appearance.watch(context.owner))))))

  override def dismissOnOutsideClick: Boolean = editor.dismissOnOutsideClick
}
