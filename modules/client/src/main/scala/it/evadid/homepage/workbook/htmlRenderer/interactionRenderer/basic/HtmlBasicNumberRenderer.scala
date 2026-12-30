package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import com.raquo.laminar.nodes.ReactiveHtmlElement
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.*
import it.evadid.homepage.webElements.basic.NumberSpinner
import it.evadid.workbook.interactions.basic.LabeledNumberInteraction
import it.evadid.workbook.sync.UpdateImportance
import org.scalajs.dom.HTMLLabelElement

object HtmlBasicNumberRenderer extends LineBasedRenderingFactory[LabeledNumberInteraction] {

  override protected def createRendering(fullInfo: FullInfo, lni: LabeledNumberInteraction): AtomarLineRendering = {

    val numberVar: Var[String] = fullInfo.interactions.boundVar(lni, UpdateImportance.MINOR)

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

    AtomarLineRendering.basicLine(fullInfo, lni, dom, "simple-number-editor")

  }
}
