package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.sortingExercise

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.HtmlButtonElement
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.sorting.SortingAttempt
import it.evadid.workbook.abstractions.WorkbookElement

/** The inline line of a sorting exercise: a button that opens the board in fullscreen and the error count. */
object SortingInlineRendering {

  private val errorCountLabelId = InteractionEditorLabel.SortingEditor("LastErrorCount")

  def line(
      fullInfo: FullInfo,
      interaction: WorkbookElement,
      state: Signal[SortingAttempt[?]],
      openButtonLabel: LanguageMapContentId,
      fullscreen: () => HtmlAppElement,
      cssClasses: String
  ): AtomarLineRendering = {
    val errorCountSignal =
      state
        .combineWith(fullInfo.signals.textSignal(errorCountLabelId))
        .map { case (state, template) =>
          val totalErrors = state.lastSessionErrorCount + state.sessionErrorCount
          template.filledIn(Seq(totalErrors.toString))
        }

    val dom: Element =
      div(
        cls := s"$cssClasses sorting-interaction--inline",
        div(
          cls := "sorting-interaction__controls",
          HtmlButtonElement.withTextLabel(
            fullInfo, openButtonLabel,
            _ => fullInfo.displayControl.setFullscreen(fullscreen())
          ).getDomElement(),
          span(
            cls := "sorting-interaction__error-count",
            child.text <-- errorCountSignal
          )
        )
      )

    AtomarLineRendering.basicLine(fullInfo, interaction, dom, cssClasses)
  }
}
