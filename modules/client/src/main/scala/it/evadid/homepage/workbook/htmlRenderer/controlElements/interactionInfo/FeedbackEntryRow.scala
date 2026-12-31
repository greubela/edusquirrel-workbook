package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.StringAsIsCodec
import it.evadid.core.util.time.InfoUtil
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.FeedbackPresentation.{Tone, createFeedbackIcon}

import java.time.Instant

/** One line of a result list, of a check or of a place an answer syncs to: its icon in its `tone`, its `heading`, its
  * `status` word, when it ended (`time`) and what it says (`text`, a `feedback-text` block), where these exist.
  */
private[interactionInfo] object FeedbackEntryRow {
  def apply(icon: UiIcon, tone: Tone, heading: Signal[String], status: Signal[String], time: Option[Instant],
      text: Option[Element]): Element =
    li(cls := s"feedback-entry feedback-status--${tone.css}",
      span(cls := "feedback-entry__icon", createFeedbackIcon(icon)),
      div(cls := "feedback-entry__body",
        div(cls := "feedback-entry__heading",
          span(cls := "feedback-test-description", child.text <-- heading),
          span(cls := "feedback-entry__meta",
            span(cls := "feedback-entry__status", child.text <-- status),
            time.map(at => timeTag(cls := "feedback-date", htmlAttr("datetime", StringAsIsCodec) := at.toString,
              title := InfoUtil.datetimeFormattedInFull(at), InfoUtil.datetimeFormattedForHumans(at))))),
        text))

  /** Feedback in plain words, keeping their line breaks: the one `feedback-text` paragraph. */
  def words(text: Signal[String]): Element = p(cls := "feedback-text", child.text <-- text)
}
