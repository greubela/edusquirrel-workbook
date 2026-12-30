package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.matching

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.HtmlButtonElement
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionFormat.{AssignmentInteractionFormat, State}
import it.evadid.workbook.interactions.assignment.{AssignmentInteraction, AssignmentLayout}

/** An assignment in its layout: lines ([[HtmlMatchingInteractionRenderer]]), a scale ([[HtmlLikertScaleRenderer]]) or a
  * board opened in fullscreen from its line ([[AssignmentBoard]]).
  */
object HtmlAssignmentRenderer extends AnswerView.Factory[AssignmentInteractionFormat.type, AssignmentInteraction] {
  // The board judges its answer with the page's grading as it is placed ([[AssignmentBoard]]): only the page shows it.
  override def showsAnyAnswer(interaction: AssignmentInteraction): Boolean = interaction.layout match {
    case AssignmentLayout.Board(_) => false
    case _ => true
  }

  override def answerView(fullInfo: FullInfo, interaction: AssignmentInteraction,
      answer: AnswerBinding[State[AssignmentInteractionFormat.type]]): AnswerView =
    interaction.layout match {
      case AssignmentLayout.Lines => HtmlMatchingInteractionRenderer.view(fullInfo, interaction, answer)
      case AssignmentLayout.Scale => HtmlLikertScaleRenderer.view(fullInfo, interaction, answer)
      case AssignmentLayout.Board(openButtonLabel) =>
        AnswerView.Inline(div(cls := "sorting-interaction sorting-interaction--inline",
          div(cls := "sorting-interaction__controls",
            HtmlButtonElement.withTextLabel(fullInfo, openButtonLabel,
              _ => fullInfo.displayControl.setFullscreen(AssignmentBoard(fullInfo, interaction))).getDomElement())),
          "sorting-interaction")
    }
}
