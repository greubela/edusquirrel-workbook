package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.editorSidePanel

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.{FeedbackPanels, InteractionFeedbackView}
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.homepage.control.info.interaction.GradingReporter

/** Feedback of the interaction edited in a fullscreen editor, in parts that
  * [[it.evadid.homepage.workbook.htmlRenderer.workbookEditors.GradingSidePanel]] places: the hint (request and text) and
  * the checks in cards of their own, and the check bar (request and overall result), which stays in view at the panel's
  * bottom. All share one view of the reporter.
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

  /** Every check with its result, when the interaction is graded. */
  def checks: Option[Element] = Option.when(gradingReporter.isGradingSupported)(FeedbackPanels.sidebarChecks(view)).flatten
    .map(part => div(cls := "feedback-panel feedback-panel--sidebar side-panel-grading", part))

  /** The check request and the overall result, when the interaction is graded. */
  def checkBar: Option[Element] = Option.when(gradingReporter.isGradingSupported)(FeedbackPanels.sidebarCheckBar(view)).flatten
    .map(part => div(cls := "feedback-panel feedback-panel--sidebar side-panel-check-bar", part))

  override def getDomElement(): Element = div(cls := "side-panel-interaction", hints, checks, checkBar)
}
