package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{ButtonState, HtmlButtonElement, UiIcon}
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.FeedbackPresentation.*
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement, WorkbookLabel}
import it.evadid.workbook.reports.InteractionSyncReport
import it.evadid.workbook.reports.InteractionSyncReport.Status

/** The row of where an interaction's answer is kept: how many places confirmed it, as a [[ResultButton]] with a dot per
  * place whose list names each place and whether it confirmed the answer | the settings choosing the places | the
  * request to sync now. With no place, sync is off.
  */
private[interactionInfo] object SyncRow {
  def apply[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F]): InteractionRow = {
    val summary = fullInfo.reporters.reportersFor(interaction).sync.report
    def text(id: LanguageMapContentId) = fullInfo.signals.textSignal(id)
    val count = summary.map(current => (current.status, current.confirmed, current.total)).distinct.flatMapSwitch {
      case (Status.Disabled, _, _) => text(WorkbookLabel.InteractionRow("SyncOff"))
      case (_, confirmed, total) => text(WorkbookLabel.InteractionRow("Synced")).map(_.filledIn(Seq(confirmed.toString, total.toString)))
    }
    InteractionRow("sync", summary.map(_.status).distinct.map(icon), WorkbookLabel.InteractionRow("Sync"), count, Val(None), () => InteractionRow.Columns(
      child <-- summary.map(_.status == Status.Disabled).distinct.map {
        case true => span(cls := "interaction-drawer__note", child.text <-- count)
        case false => ResultButton(summary.map(current => tone(current.status)), summary.map(_.places.map(place => placeTone(place.confirmed))),
          count, ul(cls := "feedback-entries feedback-section-content", children <-- summary.map(_.places.map(place =>
            FeedbackEntryRow(placeTone(place.confirmed).icon, placeTone(place.confirmed), text(place.definition.title),
              text(if place.confirmed then WorkbookLabel.InteractionRow("PlaceSynced") else WorkbookLabel.InteractionRow("PlacePending")), None, None)))), count)
      },
      button(typ := "button", cls := "interaction-drawer__link", UiIcon.Settings.element,
        span(child.text <-- text(WorkbookLabel.InteractionRow("ChangePlaces"))), onClick --> (_ => fullInfo.displayControl.showSettings(true))),
      HtmlButtonElement(summary.map(current => ButtonState(Some(UiIcon.SyncPartial),
          enabled = current.status == Status.Unsynced || current.status == Status.Partial)), _.element, None, _ => {
        fullInfo.interactions.commitCurrentState(interaction)
        fullInfo.interactions.sync.synchronize(interaction)
      }, cls := "feedback-action", span(cls := "feedback-button-label", child.text <-- text(WorkbookLabel.InteractionRow("StartSync")))).getDomElement()))
  }

  private def icon(status: Status): UiIcon = status match {
    case Status.Disabled => UiIcon.SyncOff
    case Status.Unsynced => UiIcon.SyncFailed
    case Status.Partial => UiIcon.SyncPartial
    case Status.Synced => UiIcon.SyncDone
  }

  private def tone(status: Status): Tone = status match {
    case Status.Synced => Tone.Correct
    case Status.Partial => Tone.Partial
    case Status.Unsynced => Tone.Incorrect
    case Status.Disabled => Tone.Neutral
  }

  private def placeTone(confirmed: Boolean): Tone = if confirmed then Tone.Correct else Tone.Pending
}
