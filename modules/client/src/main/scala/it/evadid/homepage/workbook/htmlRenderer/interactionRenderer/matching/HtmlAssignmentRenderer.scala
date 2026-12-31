package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.matching

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.WorkbookContentPreview
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.abstractions.InteractionFormat.{AssignmentInteractionFormat, State}
import it.evadid.workbook.interactions.assignment.{AssignmentInteraction, AssignmentLayout, AssignmentState}

/** An assignment in its layout: lines ([[HtmlMatchingInteractionRenderer]]), a scale ([[HtmlLikertScaleRenderer]]) or a
  * board: in the line the categories, each with how many items are placed on it and how many of them the last
  * assessment found wrong, and how many are not placed yet; the button (named by the layout) opens the board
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

  private def boardSummary(fullInfo: FullInfo, interaction: AssignmentInteraction, answer: AnswerBinding[AssignmentState]): Element = {
    def label(key: String): Signal[String] = fullInfo.signals.textSignal(InteractionEditorLabel.SortingEditor(key))
    val placed = answer.answer.signal.map(interaction.categoriesOf)
    def count(field: Int): Signal[String] = placed.combineWith(answer.wrongParts, label("SummaryPlaced"), label("SummaryWrong")).map {
      (categories, wrong, placedText, wrongText) =>
        val items = categories.zipWithIndex.collect { case (Some(`field`), item) => item }
        val wrongCount = items.count(wrong)
        (placedText.filledIn(Seq(items.size.toString)) +: Option.when(wrongCount > 0)(wrongText.filledIn(Seq(wrongCount.toString))).toSeq)
          .mkString(", ")
    }
    val open = placed.map(_.count(_.isEmpty))
    div(cls := "sorting-summary",
      ul(cls := "sorting-summary__categories", interaction.categories.indices.map { field =>
        val title = WorkbookContentPreview(fullInfo, interaction.categories(field))
        li(cls := "sorting-summary__category",
          div(cls := "sorting-summary__title", title.content),
          span(cls := "sorting-summary__count", text <-- count(field)))
      }),
      p(cls := "sorting-summary__open", hidden <-- open.map(_ == 0),
        text <-- open.combineWith(label("SummaryOpen")).map((count, template) => template.filledIn(Seq(count.toString)))))
  }
}
