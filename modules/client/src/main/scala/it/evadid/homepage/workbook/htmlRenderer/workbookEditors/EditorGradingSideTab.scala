package it.evadid.homepage.workbook.htmlRenderer.workbookEditors

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{HtmlTabElement, UiIcon}

/** The side tab with the task, its modules and the feedback ([[GradingSidePanel]]); first in every
  * [[EditorWithSidePanel]].
  */
final class EditorGradingSideTab(panel: GradingSidePanel[?]) extends HtmlTabElement[Any] {
  override val tabKey: String = "grading"
  override def caption(context: Any): Signal[String] =
    panel.fullInfo.signals.textSignal(InteractionEditorLabel.Editor("SidePanelGradingTab"))
  override def icon: UiIcon = UiIcon.Task
  override def content(context: Any): HtmlAppElement = panel
}
