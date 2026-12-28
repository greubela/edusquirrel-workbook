package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.{ButtonState, HtmlButtonElement, UiIcon}
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.FeedbackPresentation.*
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.reports.{GradingAction, GradingSummary}

/** The grading parts an interaction's rows and side tabs share ([[TestRow]], [[TestPanel]]): the check request and the
  * result list. All render from one [[InteractionFeedbackView]] (and thus one `GradingReporter`).
  */
object FeedbackPanels {

  private[interactionInfo] def tone(tone: Signal[Tone], base: String): Modifier[HtmlElement] =
    cls <-- tone.map(value => s"$base feedback-status--${value.css}")

  /** The check request named `label`, enabled while a check can be asked for ([[GradingAction.requestable]]). While
    * grading runs, the button shows the pending spinner in place of its icon, so a click is answered at once.
    */
  private[interactionInfo] def gradingButton[F <: InteractionFormat](view: InteractionFeedbackView[F], label: Signal[String]): Element = {
    val state = view.gradingAction.map(action =>
      ButtonState(Some(UiIcon.FeedbackCheck), enabled = action.requestable, loading = action == GradingAction.Running))
    HtmlButtonElement(state, createFeedbackIcon, Some(() => createFeedbackIcon(UiIcon.FeedbackPending)), _ => view.requestGrading(),
      cls := "feedback-action feedback-action--primary", title <-- label,
      span(cls := "feedback-button-label", child.text <-- label)).getDomElement()
  }

  private def entryRow[F <: InteractionFormat](view: InteractionFeedbackView[F], entry: GradingSummary.Entry): Element =
    FeedbackEntryRow(if entry.hidden then UiIcon.FeedbackHidden else entry.tone.icon, entry.tone, view.title(entry),
      view.label(entry.statusLabel), entry.result.filter(_ => entry.executed && !entry.hidden).flatMap(_.time), view.feedback(entry))

  /** Every check of `part` of the grading (all of it, or its required or optional checks) with its result. */
  private[interactionInfo] def gradingEntries[F <: InteractionFormat](view: InteractionFeedbackView[F],
      part: GradingSummary => GradingSummary = identity): Element =
    ul(cls := "feedback-entries feedback-section-content", children <-- view.grading.map(summary => part(summary).entries.map(entryRow(view, _))))
}
