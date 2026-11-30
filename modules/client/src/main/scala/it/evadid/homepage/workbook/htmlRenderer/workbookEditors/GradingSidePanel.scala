package it.evadid.homepage.workbook.htmlRenderer.workbookEditors

import it.evadid.workbook.abstractions.{InteractionEditorLabel, WorkbookLabel}

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.info.interaction.GradingReporter
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{HtmlTabElement, HtmlTabbedElement, UiIcon}
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.ElementCard
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.editorSidePanel.InteractionInfoSidebar
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookDisplayElement, WorkbookInteractionElement}

/** The grading-related side panel of a fullscreen editor ([[EditorGradingSideTab]]): the task on top (collapsible,
  * as it may be long), then the task's modules (previews, replays; several share one card as tabs, so only the chosen
  * one takes room), then the interaction's hints and, below them, its grading, each in a card of its own.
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

  /** One module as a tab: its headline is the caption, its content the panel. */
  private def moduleTab(card: ElementCard): HtmlTabElement[Unit] = new HtmlTabElement[Unit] {
    override def tabKey: String = card.headline.fullId
    override def caption(context: Unit): Signal[String] = fullInfo.signals.textSignal(card.headline)
    override def icon: UiIcon = card.icon.getOrElse(UiIcon.Outline)
    override def content(context: Unit): HtmlAppElement =
      HtmlAppElement(div(cls := "element-card-content", children <-- card.content.allElementsSignal))
  }

  private def modules: Option[Element] = additionalModules match {
    case Seq() => None
    case Seq(single) => Some(single.getDomElement())
    case several => Some(div(cls := "element-card side-panel-previews",
      HtmlTabbedElement.selectable(several.map(moduleTab), (), fullInfo.signals.textSignal(InteractionEditorLabel.Editor("SidePanelPreviews")))
        .element(panelModifiers = Seq(cls := "side-panel-previews__panel"))))
  }

  private lazy val feedback = InteractionInfoSidebar(fullInfo, interaction, gradingReporter)

  override def getDomElement(): Element =
    div(cls := "grading-side-panel",
      instructionCard.map(card => div(cls := "side-panel-instruction", card)),
      modules.map(element => div(cls := "side-panel-modules", element)),
      // Hints first; the grading, with all its checks, below them.
      feedback.hints.map(part => div(cls := "side-panel-feedback",
        ElementCard(fullInfo, WorkbookLabel.FeedbackPanel("ScaffoldingTitle"), part).getDomElement())),
      feedback.grading.map(part => div(cls := "side-panel-feedback",
        ElementCard(fullInfo, WorkbookLabel.FeedbackPanel("GradingTitle"), part).getDomElement())))
}
