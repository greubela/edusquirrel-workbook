package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import com.raquo.laminar.nodes.ReactiveHtmlElement
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionFormat.{LabeledCheckboxInteractionFormat, State}
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.*
import it.evadid.workbook.interactions.basic.LabeledCheckboxInteraction
import org.scalajs.dom.HTMLLabelElement

object HtmlBasicCheckboxRenderer extends AnswerView.Factory[LabeledCheckboxInteractionFormat.type, LabeledCheckboxInteraction] {

  override def answerView(fullInfo: FullInfo, lci: LabeledCheckboxInteraction, answer: AnswerBinding[State[LabeledCheckboxInteractionFormat.type]]): AnswerView = {
    val checkboxVar = answer.answer

    val dom: ReactiveHtmlElement[HTMLLabelElement] =
      label(
        cls := "simple-boolean-editor__body",
        input(
          typ := "checkbox",
          cls := "simple-boolean-editor__checkbox",
          controlled(
            checked <-- checkboxVar.signal,
            onInput.mapToChecked --> checkboxVar.writer
          )
        ),
        span(
          cls := "simple-boolean-editor__label-text",
          text <-- fullInfo.signals.textSignal(lci.checkboxLabel)
        )
      )

    AnswerView.Inline(dom, "simple-boolean-editor")
  }

}

