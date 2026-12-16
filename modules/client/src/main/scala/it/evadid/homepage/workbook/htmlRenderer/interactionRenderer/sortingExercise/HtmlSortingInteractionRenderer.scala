package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.sortingExercise

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.interactions.sorting.sortingExercise.SortingInteraction

object HtmlSortingInteractionRenderer extends LineBasedRenderingFactory[SortingInteraction] {

  override protected def createRendering(fullInfo: FullInfo, interaction: SortingInteraction): AtomarLineRendering =
    SortingInlineRendering.line(
      fullInfo, interaction, fullInfo.interactions.answerSignal(interaction), interaction.openButtonLabel,
      () => HtmlSortingExerciseFullscreenElement(fullInfo, interaction),
      "sorting-interaction"
    )
}
