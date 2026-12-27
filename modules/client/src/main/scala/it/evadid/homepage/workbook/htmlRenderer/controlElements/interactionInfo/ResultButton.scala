package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.HoverBox
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.FeedbackPresentation.Tone
import org.scalajs.dom

import java.util.UUID

/** A result in short: a dot per part in the part's tone (`dots`) and `label` (e.g. "1/2 required tests"), in the
  * overall `tone`. Hovering or focusing it shows `entries`, a list of [[FeedbackEntryRow]]s, under `label`; a click
  * focuses it, so the list stays until a click beside it (also by touch and keyboard). `name` names it for assistive
  * technology, where it says more than `label`.
  */
private[interactionInfo] object ResultButton {
  def apply(tone: Signal[Tone], dots: Signal[Seq[Tone]], label: Signal[String], entries: Element,
      name: Signal[String]): Element =
    button(typ := "button", FeedbackPanels.tone(tone, "feedback-action feedback-bar-result"),
      aria.label <-- name, title <-- name,
      span(cls := "feedback-bar-result__dots", aria.hidden := true,
        children <-- dots.map(_.map(dot => span(cls := s"feedback-bar-result__dot feedback-status--${dot.css}")))),
      span(cls := "feedback-button-label", child.text <-- label),
      HoverBox(s"result-${UUID.randomUUID()}", div(cls := "hover-box--neutral feedback-result-box",
        p(cls := "feedback-result-box__title", child.text <-- name), entries), placement = HoverBox.Placement.Below),
      // Safari and touch browsers do not focus a pressed button by themselves.
      onClick --> (event => event.currentTarget.asInstanceOf[dom.html.Element].focus()))
}
