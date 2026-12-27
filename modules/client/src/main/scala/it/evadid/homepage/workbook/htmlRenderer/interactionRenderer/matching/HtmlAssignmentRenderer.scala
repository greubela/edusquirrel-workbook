package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.matching

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.HtmlButtonElement
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.AtomarLineRendering
import it.evadid.workbook.interactions.assignment.{AssignmentInteraction, AssignmentLayout}

/** An assignment in its layout: lines ([[HtmlMatchingInteractionRenderer]]), a scale ([[HtmlLikertScaleRenderer]]) or a
  * board opened in fullscreen from its line ([[AssignmentBoard]]).
  */
object HtmlAssignmentRenderer extends LineBasedRenderingFactory[AssignmentInteraction] {
  override protected def createRendering(fullInfo: FullInfo, interaction: AssignmentInteraction): AtomarLineRendering =
    interaction.layout match {
      case AssignmentLayout.Lines => HtmlMatchingInteractionRenderer.rendering(fullInfo, interaction)
      case AssignmentLayout.Scale => HtmlLikertScaleRenderer.rendering(fullInfo, interaction)
      case AssignmentLayout.Board(openButtonLabel) =>
        AtomarLineRendering.basicLine(fullInfo, interaction, div(cls := "sorting-interaction sorting-interaction--inline",
          div(cls := "sorting-interaction__controls",
            HtmlButtonElement.withTextLabel(fullInfo, openButtonLabel,
              _ => fullInfo.displayControl.setFullscreen(AssignmentBoard(fullInfo, interaction))).getDomElement())),
          "sorting-interaction")
    }
}
