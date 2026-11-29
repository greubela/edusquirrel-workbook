package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.info.interaction.SyncReporter
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.LaminarRenderHelper
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.InteractionInfoPanelIcons.*
import it.evadid.workbook.abstractions.TypeOfTextDisplay.*
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}

case class IconSync[F <: InteractionFormat](fullInfo: FullInfo, laminarHelper: LaminarRenderHelper, workbookInteractionElement: WorkbookInteractionElement[F]) {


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
        case Status.Disabled => ("basic/syncInfoTooltipDisabled", Seq.empty)
        case Status.Unsynced => ("basic/syncInfoTooltipWarning", Seq(report.total.toString))
        case Status.Partial => ("basic/syncInfoTooltipPartial", Seq(report.confirmed.toString, report.total.toString))
        case Status.Synced => ("basic/syncInfoTooltipFull", Seq(report.total.toString))
      }
      laminarHelper.contentIdStringSignal(key, PLAINTEXT_UNDERSCORE_REPLACABLE, arguments)
    }, "basic/syncInfoLabel", () => onSyncRequested())
  }

  /** Like the grading icon, a click starts the work: the current answer is committed and synchronized. */
  def onSyncRequested(): Unit = {
    fullInfo.interactions.commitCurrentState(workbookInteractionElement)
    fullInfo.interactions.sync.synchronize(workbookInteractionElement)
    ()
  }
}
