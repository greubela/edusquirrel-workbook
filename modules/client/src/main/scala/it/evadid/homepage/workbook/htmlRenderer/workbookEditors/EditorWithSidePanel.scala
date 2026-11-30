package it.evadid.homepage.workbook.htmlRenderer.workbookEditors

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{HtmlTabElement, HtmlTabbedElement}
import it.evadid.homepage.webElements.editor.abstractions.SimpleWebEditor
import it.evadid.homepage.webElements.editor.code.EvaEditor.EditorAppearance

/** A fullscreen editor with a tabbed side panel: the task's grading tab first, then the editor's own
  * [[SimpleWebEditor.sideTabs]] (Eva's settings, class diagram and program output). The grading tab is selected
  * initially, the editor's [[SimpleWebEditor.sideTabRequests]] select others; only the selected tab's content exists. The panel is an editor shell in the editor's light or dark theme, so the task,
  * feedback and the editor's tabs look like part of the editor.
  */
final case class EditorWithSidePanel(editor: SimpleWebEditor[?, ?], grading: GradingSidePanel[?]) extends HtmlAppElement {
  private val tabs: Seq[HtmlTabElement[Any]] = EditorGradingSideTab(grading) +: editor.sideTabs

  private val chosen = Var(tabs.headOption)

  lazy val sidePanel: HtmlTabbedElement[Unit, HtmlTabElement[Any]] = HtmlTabbedElement(Val(tabs), (), chosen.signal,
    tab => chosen.set(Some(tab)), grading.fullInfo.signals.textSignal(InteractionEditorLabel.Editor("SidePanelTabs")))

  private val appearance = EditorAppearance()

  override def getDomElement(): Element =
    div(cls := "editor-with-side-panel",
      div(cls := "fullscreen-editor", editor.getDomElement()),
      sidePanel.element(root = Seq(cls := "editor-side-panel editor-appearance", dataAttr("editor-theme") <-- appearance.theme,
        editor.sideTabRequests.map(key => tabs.find(_.tabKey == key)).collect { case Some(tab) => Some(tab) } --> chosen.writer,
        onMountCallback(context => appearance.watch(context.owner)))))

  override def dismissOnOutsideClick: Boolean = editor.dismissOnOutsideClick
}
