package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.matching

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.FeedbackPresentation.Tone
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.ElementCard
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.abstractions.InteractionFormat.{AssignmentInteractionFormat, State}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.interactions.assignment.{AssignmentInteraction, AssignmentLayout, AssignmentState}

/** An assignment in its layout: lines ([[HtmlMatchingInteractionRenderer]]), a scale ([[HtmlLikertScaleRenderer]]) or a
  * board: in the line a card per category with a coloured square per item placed there, and one for the items not
  * placed yet ([[boardSummary]]); the button (named by the layout) opens the board
  * ([[AssignmentBoard]]) in full screen.
  */
object HtmlAssignmentRenderer extends AnswerView.Factory[AssignmentInteractionFormat.type, AssignmentInteraction] {
  override def answerView(fullInfo: FullInfo, interaction: AssignmentInteraction,
      answer: AnswerBinding[State[AssignmentInteractionFormat.type]]): AnswerView =
    interaction.layout match {
      case AssignmentLayout.Lines => HtmlMatchingInteractionRenderer.view(fullInfo, interaction, answer)
      case AssignmentLayout.Scale => HtmlLikertScaleRenderer.view(fullInfo, interaction, answer)
      case AssignmentLayout.Board(openButtonLabel) =>
        AnswerView.Inline(boardSummary(fullInfo, interaction, answer), "sorting-interaction",
          Some(AnswerView.EditorButton(openButtonLabel, () => AssignmentBoard(fullInfo, interaction, answer))))
    }

  /** The board in brief: a card ([[ElementCard]]) per category, headed by its name, holding a square per item placed there, coloured as
    * judged ([[AnswerBinding.assessed]]: right, wrong, or neutral while not judged), and a card of neutral squares for
    * the items not placed yet (`placed` false), which are neither right nor wrong. Each card names its counts for
    * assistive technology and on hover.
    */
  private def boardSummary(fullInfo: FullInfo, interaction: AssignmentInteraction, answer: AnswerBinding[AssignmentState]): Element = {
    def label(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)
    def card(heading: WorkbookContent, items: Signal[Seq[Int]], placed: Boolean, name: Signal[String],
        modifiers: Modifier[HtmlElement]*): Element = {
      val marks = items.combineWith(answer.assessed, answer.wrongParts).map((shown, assessed, wrong) => shown.map(item =>
        if wrong(item) then Tone.Incorrect else if placed && assessed then Tone.Correct else Tone.Neutral))
      ElementCard(fullInfo, heading, div(cls := "sorting-summary__items", aria.hidden := true,
        children <-- marks.map(_.map(tone => span(cls := s"sorting-summary__item feedback-status--${tone.css}")))))
        .domElement.amend(role := "group", aria.label <-- name, title <-- name, modifiers)
    }
    def counted(items: Signal[Seq[Int]]): Signal[String] =
      items.combineWith(answer.wrongParts, label(InteractionEditorLabel.SortingEditor("SummaryPlaced")),
          label(InteractionEditorLabel.SortingEditor("SummaryWrong"))).map { (placed, wrong, placedText, wrongText) =>
        val wrongCount = placed.count(wrong)
        (placedText.filledIn(Seq(placed.size.toString)) +: Option.when(wrongCount > 0)(wrongText.filledIn(Seq(wrongCount.toString))).toSeq)
          .mkString(", ")
      }
    val open = answer.answer.signal.map(interaction.unassignedItems)
    div(cls := "sorting-summary",
      interaction.categories.indices.map { field =>
        val items = answer.answer.signal.map(interaction.itemsIn(_, field))
        card(interaction.categories(field), items, placed = true, counted(items))
      },
      card(WorkbookContent(InteractionEditorLabel.SortingEditor("Unassigned")), open, placed = false,
        open.combineWith(label(InteractionEditorLabel.SortingEditor("SummaryOpen"))).map((items, template) => template.filledIn(Seq(items.size.toString))),
        cls := "sorting-summary__open", hidden <-- open.map(_.isEmpty)))
  }
}
