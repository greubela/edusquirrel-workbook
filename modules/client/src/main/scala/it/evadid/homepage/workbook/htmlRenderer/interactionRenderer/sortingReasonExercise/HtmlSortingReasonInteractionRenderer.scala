package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.sortingReasonExercise

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.sortingExercise.SortingInlineRendering
import it.evadid.workbook.interactions.sorting.sortingReasonExercise.SortingReasonInteraction

object HtmlSortingReasonInteractionRenderer extends LineBasedRenderingFactory[SortingReasonInteraction] {

  override protected def createRendering(fullInfo: FullInfo, interaction: SortingReasonInteraction): AtomarLineRendering =
    SortingInlineRendering.line(
      fullInfo, interaction, fullInfo.interactions.answerSignal(interaction), interaction.openButtonLabel,
      () => HtmlSortingReasonExerciseFullscreenElement(fullInfo, interaction),
      "sorting-interaction sorting-reason-interaction"
    )
}
