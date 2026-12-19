package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import it.evadid.workbook.abstractions.WorkbookLabel

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.UiIcon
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
      case Status.NotRequested => UiIcon.ScaffoldingNone
      case Status.Pending => UiIcon.ScaffoldingPending
      case Status.Error => UiIcon.ScaffoldingError
      case Status.Ready => UiIcon.ScaffoldingReady
    }, current => current.feedback match {
      case Some(feedback) => fullInfo.signals.languageSelection.map(feedback.resolveText)
      case None => fullInfo.signals.textSignal(current.status.message)
    }, WorkbookLabel.ScaffoldingStatus("Label"), current => current.status == Status.NotRequested || current.status == Status.Error,
      () => onScaffoldingRequested())
  }

  /** The grading icon, one stable element following `summary` (see [[InteractionInfoPanel.statusIcon]]). */
  def gradingIcon(summary: Signal[GradingSummary]): Element = {
    import it.evadid.workbook.abstractions.grading.GradingStatus.*
    if !gradingReporter.isGradingSupported then div()
    else InteractionInfoPanel.statusIcon(fullInfo, "grading-info", summary, (report: GradingSummary) => report.status match {
      case NotRequested => UiIcon.GradingUnrequested
      case NotFinished => UiIcon.GradingPending
      case TestError(_) => UiIcon.GradingError
      case Incorrect => UiIcon.GradingIncorrect
      case Correct => UiIcon.GradingCorrect
      case PartiallyCorrect => UiIcon.GradingPartial
    }, report => {
      val (key, arguments) = report.status match {
        case NotRequested => (WorkbookLabel.GradingIcon("TooltipStart"), Seq(report.total.toString))
        case NotFinished => (WorkbookLabel.GradingIcon("TooltipUnfinished"), Seq(report.unfinished.toString, report.correct.toString, report.total.toString))
        case TestError(_) => (WorkbookLabel.GradingIcon("TooltipError"), Seq(report.retries.toString, report.correct.toString, report.total.toString))
        case _ => (WorkbookLabel.GradingIcon("TooltipNrCorrect"), Seq(report.correct.toString, report.total.toString))
      }
      fullInfo.signals.textSignal(key, arguments)
    }, WorkbookLabel.GradingIcon("Label"), report => report.status != NotFinished && report.status != Correct,
      () => onGradingRequested(), Some(InteractionFeedbackPanel.railSummary(fullInfo, workbookInteractionElement, gradingReporter) ->
        summary.map(report => report.entries.exists(_.executed) && !report.pending).distinct))
  }

  def onScaffoldingRequested(): Unit = {
    fullInfo.interactions.feedback(workbookInteractionElement).getOrCalculateScaffolding(retryErrors = true)
  }

  /** Grades what the student sees: edits an editor shows but has not committed are committed first. */
  def onGradingRequested(): Unit = fullInfo.interactions.requestGrading(workbookInteractionElement)

}
