package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.sortingReasonExercise

import it.evadid.workbook.abstractions.InteractionEditorLabel

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.homepage.webElements.basic.HtmlButtonElement
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.interactions.sorting.sortingReasonExercise.SortingReasonInteraction

object HtmlSortingReasonInteractionRenderer extends LineBasedRenderingFactory[SortingReasonInteraction] {

  private val errorCountLabelId = InteractionEditorLabel.SortingEditor("LastErrorCount")

  override protected def createRendering(fullInfo: FullInfo, interaction: SortingReasonInteraction): AtomarLineRendering = {
    val errorCountSignal =
      fullInfo.interactions.answerSignal(interaction)
        .combineWith(fullInfo.signals.textSignal(errorCountLabelId))
        .map { case (state, template) =>
          val totalErrors = state.lastSessionErrorCount + state.sessionErrorCount
          template.replace("{count}", totalErrors.toString)
        }

    val dom: Element =
      div(
        cls := "sorting-interaction sorting-reason-interaction sorting-interaction--inline",
        div(
          cls := "sorting-interaction__controls",
          HtmlButtonElement.withTextLabel(
            fullInfo, interaction.openButtonLabel,
            _ => fullInfo.displayControl.setFullscreen(HtmlSortingReasonExerciseFullscreenElement(fullInfo, interaction)),
            HtmlButtonElement.stdConfig
          ).getDomElement(),
          span(
            cls := "sorting-interaction__error-count",
            child.text <-- errorCountSignal
          )
        )
      )

    AtomarLineRendering.basicLine(fullInfo, interaction, dom, "sorting-interaction sorting-reason-interaction")
  }
}
