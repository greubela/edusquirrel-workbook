package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.workbook.htmlRenderer.LaminarRenderHelper
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.FeedbackPanels.Placement
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.homepage.control.info.interaction.GradingReporter

/** Feedback below an exercise in the workbook overview; the editor sidebar renders the same parts. */
case class InteractionFeedbackPanel[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F], gradingReporter: GradingReporter) extends HtmlAppElement {
  override def getDomElement(): Element =
    div(cls := "feedback-panel feedback-panel--overview",
      FeedbackPanels.panel(new InteractionFeedbackView(interaction, gradingReporter, fullInfo, laminarHelper(fullInfo)), Placement.Overview))
}

object InteractionFeedbackPanel {
  /** A line's own hint and check controls ([[FeedbackPanels.barControls]]); `open` opens the interaction's editor. */
  def barControls[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F], gradingReporter: GradingReporter,
      open: () => Unit): Seq[Element] =
    FeedbackPanels.barControls(view(fullInfo, interaction, gradingReporter), open)

  /** The rail's summary of the checks ([[FeedbackPanels.railSummary]]). */
  def railSummary[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F], gradingReporter: GradingReporter): HtmlElement =
    FeedbackPanels.railSummary(view(fullInfo, interaction, gradingReporter))

  private def view[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F], gradingReporter: GradingReporter) =
    new InteractionFeedbackView(interaction, gradingReporter, fullInfo, LaminarRenderHelper(fullInfo))
}
