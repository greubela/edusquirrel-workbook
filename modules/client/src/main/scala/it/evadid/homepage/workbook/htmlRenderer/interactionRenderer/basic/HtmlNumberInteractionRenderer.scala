package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.NumberField
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionFormat.{State, TextInteractionFormat}
import it.evadid.workbook.interactions.basic.NumberInteraction

/** A number answer: its label and its field ([[NumberField]]). */
object HtmlNumberInteractionRenderer extends AnswerView.Factory[TextInteractionFormat.type, NumberInteraction] {

  override def answerView(fullInfo: FullInfo, element: NumberInteraction, answer: AnswerBinding[State[TextInteractionFormat.type]]): AnswerView = {
    val name = element.label.map(fullInfo.signals.textSignal(_))
    AnswerView.Inline(div(cls := "number-answer__body",
      label(cls := "number-answer__line",
        name.map(shown => span(cls := "number-answer__label", text <-- shown)),
        NumberField(fullInfo, answer.textDraft(identity, (_, typed) => typed), element.mode, name))), "number-answer")
  }
}
