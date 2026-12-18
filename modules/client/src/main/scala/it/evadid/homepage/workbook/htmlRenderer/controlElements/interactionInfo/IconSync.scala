package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import it.evadid.workbook.abstractions.WorkbookLabel

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.info.interaction.SyncReporter
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.InteractionInfoPanelIcons.*
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}

case class IconSync[F <: InteractionFormat](fullInfo: FullInfo, workbookInteractionElement: WorkbookInteractionElement[F]) {


  lazy val syncReport: Signal[SyncReporter.Report] = fullInfo.reporters.reportersFor(workbookInteractionElement).sync.report

  lazy val element: Element = {
    import SyncReporter.Status
    InteractionInfoPanel.statusIcon(fullInfo, "sync-info", syncReport, (report: SyncReporter.Report) => report.status match {
      case Status.Disabled => ("disabled", () => createCloudDisabledSvg())
      case Status.Unsynced => ("unsynced", () => createCloudUnsyncedSvg())
      case Status.Partial => ("partial", () => createCloudPartiallySyncedSvg())
      case Status.Synced => ("synced", () => createCloudFullySyncedSvg())
    }, report => {
      val (key, arguments) = report.status match {
        case Status.Disabled => (WorkbookLabel.SyncIcon("TooltipDisabled"), Seq.empty[String])
        case Status.Unsynced => (WorkbookLabel.SyncIcon("TooltipWarning"), Seq(report.total.toString))
        case Status.Partial => (WorkbookLabel.SyncIcon("TooltipPartial"), Seq(report.confirmed.toString, report.total.toString))
        case Status.Synced => (WorkbookLabel.SyncIcon("TooltipFull"), Seq(report.total.toString))
      }
      fullInfo.signals.textSignal(key, arguments)
    }, WorkbookLabel.SyncIcon("Label"), report => report.status == Status.Unsynced || report.status == Status.Partial,
      () => onSyncRequested())
  }

  /** Like the grading icon, a click starts the work: the current answer is committed and synchronized. */
  def onSyncRequested(): Unit = {
    fullInfo.interactions.commitCurrentState(workbookInteractionElement)
    fullInfo.interactions.sync.synchronize(workbookInteractionElement)
    ()
  }
}
