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

  /** One stable element: only the icon and tooltip follow the report. Pressing the icon can change the report
   * (an editor writes its typed text on blur), and a replaced element would lose the click.
   */
  lazy val element: Element = {
    import SyncReporter.Status
    val icon = syncReport.map(_.status).distinct.map {
      case Status.Disabled => createCloudDisabledSvg()
      case Status.Unsynced => createCloudUnsyncedSvg()
      case Status.Partial => createCloudPartiallySyncedSvg()
      case Status.Synced => createCloudFullySyncedSvg()
    }
    val tooltip = syncReport.flatMapSwitch { report =>
      val (key, arguments) = report.status match {
        case Status.Disabled => ("basic/syncInfoTooltipDisabled", Seq.empty)
        case Status.Unsynced => ("basic/syncInfoTooltipWarning", Seq(report.total.toString))
        case Status.Partial => ("basic/syncInfoTooltipPartial", Seq(report.confirmed.toString, report.total.toString))
        case Status.Synced => ("basic/syncInfoTooltipFull", Seq(report.total.toString))
      }
      laminarHelper.contentIdStringSignal(key, PLAINTEXT_UNDERSCORE_REPLACABLE, arguments)
    }
    div(cls := "info-svg-container sync-info clickable", role := "button", tabIndex := 0,
      laminarHelper.createTooltip(tooltip), aria.label <-- tooltip,
      child <-- icon,
      span(aria.hidden := true, child.text <-- laminarHelper.plaintextStringSignal("basic/syncInfoLabel")),
      onClick --> (_ => onSyncRequested()),
      onKeyDown.filter(event => event.key == "Enter" || event.key == " ") --> { event =>
        event.preventDefault()
        onSyncRequested()
      })
  }

  /** Like the grading icon, a click starts the work: the current answer is committed and synchronized. */
  def onSyncRequested(): Unit = {
    fullInfo.interactions.commitCurrentState(workbookInteractionElement)
    fullInfo.interactions.sync.synchronize(workbookInteractionElement)
    ()
  }
}
