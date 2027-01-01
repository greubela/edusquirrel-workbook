package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{ButtonState, HtmlButtonElement, UiIcon}
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.FeedbackPresentation.*
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement, WorkbookLabel}
import it.evadid.workbook.reports.InteractionSyncReport
import it.evadid.workbook.reports.InteractionSyncReport.{PlaceState, Status}

/** The row of where the answers to `interactions` are kept, as one ([[InteractionSyncReport.Summary.and]]): how many places confirmed it, as a [[ResultButton]] with a dot per
  * place whose list names each place and where it stands (confirmed, pending, or its last write failed, when and why) |
  * the settings choosing the places | the request to sync now. With no place, sync is off.
  */
private[interactionInfo] object SyncRow {
  def apply(fullInfo: FullInfo, interactions: Seq[WorkbookInteractionElement[? <: InteractionFormat]]): InteractionRow = {
    val summary = Signal.combineSeq(interactions.map(fullInfo.reporters.reportersFor(_).sync.report)).map(_.reduce(_ and _))

    def text(id: LanguageMapContentId) = fullInfo.signals.textSignal(id)

    val count = summary.map(current => (current.status, current.confirmed, current.total)).distinct.flatMapSwitch {
      case (Status.Disabled, _, _) => text(WorkbookLabel.InteractionRow("SyncOff"))
      case (_, confirmed, total) => text(WorkbookLabel.InteractionRow("Synced")).map(_.filledIn(Seq(confirmed.toString, total.toString)))
    }
    InteractionRow("sync", InteractionRow.Entry(summary.map(_.status).distinct.map(icon), WorkbookLabel.InteractionRow("Sync"), count), () => InteractionRow.Columns(
      child <-- summary.map(_.status == Status.Disabled).distinct.map {
        case true => span(cls := "interaction-drawer__note", child.text <-- count)
        case false => ResultButton(summary.map(current => tone(current.status)), summary.map(_.places.map(place => placeTone(place.state))),
          count, ul(cls := "feedback-entries feedback-section-content", children <-- summary.map(_.places.map(place => place.state match {
            case PlaceState.Confirmed => FeedbackEntryRow(Tone.Correct.icon, Tone.Correct, text(place.definition.title),
              text(WorkbookLabel.InteractionRow("PlaceSynced")), None, None)
            case PlaceState.Pending => FeedbackEntryRow(Tone.Pending.icon, Tone.Pending, text(place.definition.title),
              text(WorkbookLabel.InteractionRow("PlacePending")), None, None)
            case PlaceState.Failed(failure) => FeedbackEntryRow(UiIcon.SyncFailed, Tone.Error, text(place.definition.title),
              text(WorkbookLabel.InteractionRow("PlaceFailed")), Some(failure.at), Some(FeedbackEntryRow.words(text(WorkbookLabel.failure(failure.cause)))))
          }))), count)
      },
      button(typ := "button", cls := "interaction-drawer__link", UiIcon.Settings.element,
        span(child.text <-- text(WorkbookLabel.InteractionRow("ChangePlaces"))), onClick --> (_ => fullInfo.displayControl.showSettings(true))),
      HtmlButtonElement(summary.map(current => ButtonState(Some(UiIcon.SyncPartial),
        enabled = current.status == Status.Unsynced || current.status == Status.Failed || current.status == Status.Partial)), _.element, None, _ => {
        interactions.foreach { interaction =>
          fullInfo.interactions.commitCurrentState(interaction)
          fullInfo.interactions.sync.synchronize(interaction)
        }
      }, cls := "feedback-action", span(cls := "feedback-button-label", child.text <-- text(WorkbookLabel.InteractionRow("StartSync")))).getDomElement()))
  }

  private def icon(status: Status): UiIcon = status match {
    case Status.Disabled => UiIcon.SyncOff
    case Status.Unsynced => UiIcon.SyncPartial
    case Status.Failed => UiIcon.SyncFailed
    case Status.Partial => UiIcon.SyncPartial
    case Status.Synced => UiIcon.SyncDone
  }

  private def tone(status: Status): Tone = status match {
    case Status.Synced => Tone.Correct
    case Status.Partial => Tone.Partial
    case Status.Unsynced => Tone.Pending
    case Status.Failed => Tone.Error
    case Status.Disabled => Tone.Neutral
  }

  private def placeTone(state: PlaceState): Tone = state match {
    case PlaceState.Confirmed => Tone.Correct
    case PlaceState.Pending => Tone.Pending
    case PlaceState.Failed(_) => Tone.Error
  }
}
