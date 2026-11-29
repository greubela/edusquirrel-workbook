package it.evadid.homepage.workbook.htmlRenderer.workbookEditors

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.info.interaction.GradingReporter
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.ElementCard
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.editorSidePanel.InteractionInfoSidebar
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookDisplayElement, WorkbookInteractionElement}

/** The grading-related side panel of a fullscreen editor ([[EditorGradingSideTab]]): the task on top (collapsible,
  * as it may be long), then the task's modules (previews, replays), then the interaction's feedback.
  */
final case class GradingSidePanel[F <: InteractionFormat](
    fullInfo: FullInfo,
    interaction: WorkbookInteractionElement[F],
    associatedInstruction: Option[WorkbookDisplayElement],
    gradingReporter: GradingReporter,
    additionalModules: Seq[ElementCard]
) extends HtmlAppElement {

  private def instructionCard: Option[Element] = associatedInstruction.map { displayElement =>
    val rendered = HtmlRenderFactory.renderWorkbookElement(fullInfo, displayElement).rendering.elementsWithoutContainer
    ElementCard(fullInfo, InteractionEditorLabel.Editor("SidePanelInstructionTitle"), rendered, collapsible = true).getDomElement()
  }

  override def getDomElement(): Element =
    div(cls := "grading-side-panel",
      instructionCard.map(card => div(cls := "side-panel-instruction", card)),
      div(cls := "side-panel-modules", additionalModules.map(_.getDomElement())),
      InteractionInfoSidebar(fullInfo, interaction, gradingReporter).getDomElement())
}
