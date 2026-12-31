package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.matching

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionFormat.{AssignmentInteractionFormat, State}
import it.evadid.workbook.interactions.assignment.{AssignmentInteraction, AssignmentLayout}

/** An assignment in its layout: lines ([[HtmlMatchingInteractionRenderer]]), a scale ([[HtmlLikertScaleRenderer]]) or a
  * board: its fields with the items placed so far, and the button (named by the layout) opening the board
  * ([[AssignmentBoard]]) in full screen.
  */
object HtmlAssignmentRenderer extends AnswerView.Factory[AssignmentInteractionFormat.type, AssignmentInteraction] {
  override def answerView(fullInfo: FullInfo, interaction: AssignmentInteraction,
      answer: AnswerBinding[State[AssignmentInteractionFormat.type]]): AnswerView =
    interaction.layout match {
      case AssignmentLayout.Lines => HtmlMatchingInteractionRenderer.view(fullInfo, interaction, answer)
      case AssignmentLayout.Scale => HtmlLikertScaleRenderer.view(fullInfo, interaction, answer)
      case AssignmentLayout.Board(openButtonLabel) =>
        AnswerView.Inline(div(cls := "sorting-interaction sorting-interaction--inline",
          AssignmentBoard.fields(interaction, interaction.categories.indices.map(field =>
            AssignmentBoard.field(fullInfo, interaction, field, answer.answer.signal, answer.wrongParts, _ => emptyMod)))),
          "sorting-interaction", Some(() => AssignmentBoard(fullInfo, interaction, answer)), openButtonLabel)
    }
}
