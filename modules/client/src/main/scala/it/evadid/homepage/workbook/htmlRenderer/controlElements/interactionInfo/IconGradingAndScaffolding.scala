package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.LaminarRenderHelper
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.InteractionInfoPanelIcons.*
import it.evadid.workbook.abstractions.TypeOfTextDisplay.*
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.reports.{GradingSummary, ScaffoldingReport}
import it.evadid.homepage.control.info.interaction.GradingReporter


case class IconGradingAndScaffolding[F <: InteractionFormat](
                                      fullInfo: FullInfo,
                                      laminarHelper: LaminarRenderHelper,
                                      workbookInteractionElement: WorkbookInteractionElement[F],
                                      gradingReporter: GradingReporter) {



  /** The scaffolding icon, one stable element following `report` (see [[InteractionInfoPanel.statusIcon]]). */
  def scaffoldingIcon(report: Signal[ScaffoldingReport]): Element = {
    import ScaffoldingReport.Status
    if !gradingReporter.isScaffoldingSupported then div()
    else InteractionInfoPanel.statusIcon(fullInfo, "scaffolding-info", report, (current: ScaffoldingReport) => current.status match {
      case Status.NotRequested => ("not-requested", () => createScaffoldingNothing())
      case Status.Pending => ("pending", () => createScaffoldingLoading())
      case Status.Error => ("error", () => createScaffoldingError())
      case Status.Ready => ("ready", () => createScaffoldingFinished())
    }, current => current.feedback match {
      case Some(content) => laminarHelper.plaintextStringSignal(content)
      case None => laminarHelper.plaintextStringSignal(current.status match {
        case Status.NotRequested => "basic/requestScaffoldingHint"
        case Status.Pending => "basic/scaffoldingLoading"
        case Status.Error => "basic/scaffoldingError"
        case Status.Ready => "basic/scaffoldingReady"
      })
    }, "basic/scaffoldingLabel", () => onScaffoldingRequested())
  }

  /** The grading icon, one stable element following `summary` (see [[InteractionInfoPanel.statusIcon]]). */
  def gradingIcon(summary: Signal[GradingSummary]): Element = {
    import it.evadid.workbook.abstractions.grading.GradingStatus.*
    if !gradingReporter.isGradingSupported then div()
    else InteractionInfoPanel.statusIcon(fullInfo, "grading-info", summary, (report: GradingSummary) => report.status match {
      case NotRequested => ("not-requested", () => createGradingUnrequested())
      case NotFinished => ("not-finished", () => createGradingLoading())
      case TestError(_) => ("test-error", () => createGradingTestError())
      case Incorrect => ("incorrect", () => createGradingNonePassed())
      case Correct => ("correct", () => createGradingAllPassed())
      case PartiallyCorrect => ("partially-correct", () => createGradingSomePassed())
    }, report => {
      val (key, arguments) = report.status match {
        case NotRequested => ("basic/gradingInfoTooltipStart", Seq(report.total.toString))
        case NotFinished => ("basic/gradingInfoTooltipUnfinished", Seq(report.unfinished.toString, report.correct.toString, report.total.toString))
        case TestError(_) => ("basic/gradingInfoTooltipError", Seq(report.retries.toString, report.correct.toString, report.total.toString))
        case _ => ("basic/gradingInfoTooltipNrCorrect", Seq(report.correct.toString, report.total.toString))
      }
      laminarHelper.contentIdStringSignal(key, PLAINTEXT_UNDERSCORE_REPLACABLE, arguments)
    }, "basic/gradingInfoLabel", () => onGradingRequested())
  }

  def onScaffoldingRequested(): Unit = {
    fullInfo.interactions.feedback(workbookInteractionElement).getOrCalculateScaffolding(retryErrors = true)
  }

  def onGradingRequested(): Unit = {
    fullInfo.interactions.feedback(workbookInteractionElement).getOrCalculateGrading(forceGrading = true)
  }

}
