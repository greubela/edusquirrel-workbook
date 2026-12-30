package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import com.raquo.laminar.nodes.ReactiveHtmlElement
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionFormat.{TextInteractionFormat, State}
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.*
import it.evadid.homepage.webElements.basic.NumberSpinner
import it.evadid.workbook.interactions.basic.LabeledNumberInteraction
import it.evadid.workbook.sync.UpdateImportance
import org.scalajs.dom.HTMLLabelElement

object HtmlBasicNumberRenderer extends AnswerView.Factory[TextInteractionFormat.type, LabeledNumberInteraction] {
  // Each typed digit is a minor change.
  override protected def importance: UpdateImportance = UpdateImportance.MINOR

  override def answerView(fullInfo: FullInfo, lni: LabeledNumberInteraction, answer: AnswerBinding[State[TextInteractionFormat.type]]): AnswerView = {

    val numberVar = answer.answer

    val dom: ReactiveHtmlElement[HTMLLabelElement] =
      label(
        cls := "simple-number-editor__body",
        span(
          cls := "simple-number-editor__label-text",
          text <-- fullInfo.signals.textSignal(lni.numberLabel)
        ),
        NumberSpinner(
          input(
            typ := "text",
            cls := "simple-number-editor__input",
            controlled(
              value <-- numberVar.signal,
              onInput.mapToValue --> numberVar.writer
            )
          ),
          up => numberVar.set(lni.stepped(numberVar.now(), up))
        )
      )

    AnswerView.Inline(dom, "simple-number-editor")

  }
}
