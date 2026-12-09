package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.editorSidePanel

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.{FeedbackPanels, InteractionFeedbackView}
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.homepage.control.info.interaction.GradingReporter

/** Feedback of the interaction edited in a fullscreen editor, in two parts that
  * [[it.evadid.homepage.workbook.htmlRenderer.workbookEditors.GradingSidePanel]] shows in cards of their own: the hint
  * (request and text) and, below it, the grading (request and every check). Both share one view of the reporter.
  */
case class InteractionInfoSidebar[F <: InteractionFormat](
    fullInfo: FullInfo,
    underlyingInteraction: WorkbookInteractionElement[F],
    gradingReporter: GradingReporter
) extends HtmlAppElement {
  private lazy val view = new InteractionFeedbackView(underlyingInteraction, gradingReporter, fullInfo, laminarHelper(fullInfo))

  /** The hint part, when the interaction offers hints. */
  def hints: Option[Element] = Option.when(gradingReporter.isScaffoldingSupported)(FeedbackPanels.sidebarHints(view)).flatten
    .map(parts => div(cls := "feedback-panel feedback-panel--sidebar side-panel-hints", parts))

  /** The grading part, when the interaction is graded. */
  def grading: Option[Element] = Option.when(gradingReporter.isGradingSupported)(FeedbackPanels.sidebarGrading(view)).flatten
    .map(parts => div(cls := "feedback-panel feedback-panel--sidebar side-panel-grading", parts))

  override def getDomElement(): Element = div(cls := "side-panel-interaction", hints, grading)
}
