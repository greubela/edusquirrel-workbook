package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import it.evadid.workbook.abstractions.WorkbookLabel

import it.evadid.core.datastructures.language.LanguageMapContentId

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.InteractionInfoPanelIcons.*
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.reports.{GradingSummary, ScaffoldingReport}
import it.evadid.homepage.control.info.interaction.GradingReporter
import FeedbackPresentation.message


case class IconGradingAndScaffolding[F <: InteractionFormat](
                                      fullInfo: FullInfo,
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
      case Some(feedback) => fullInfo.signals.languageSelection.map(feedback.resolveText)
      case None => fullInfo.signals.textSignal(current.status.message)
    }, WorkbookLabel.ScaffoldingStatus("Label"), () => onScaffoldingRequested())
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
        case NotRequested => (WorkbookLabel.GradingIcon("TooltipStart"), Seq(report.total.toString))
        case NotFinished => (WorkbookLabel.GradingIcon("TooltipUnfinished"), Seq(report.unfinished.toString, report.correct.toString, report.total.toString))
        case TestError(_) => (WorkbookLabel.GradingIcon("TooltipError"), Seq(report.retries.toString, report.correct.toString, report.total.toString))
        case _ => (WorkbookLabel.GradingIcon("TooltipNrCorrect"), Seq(report.correct.toString, report.total.toString))
      }
      fullInfo.signals.textSignal(key, arguments)
    }, WorkbookLabel.GradingIcon("Label"), () => onGradingRequested())
  }

  def onScaffoldingRequested(): Unit = {
    fullInfo.interactions.feedback(workbookInteractionElement).getOrCalculateScaffolding(retryErrors = true)
  }

  /** Grades what the student sees: edits an editor shows but has not committed are committed first. */
  def onGradingRequested(): Unit = fullInfo.interactions.requestGrading(workbookInteractionElement)

}
