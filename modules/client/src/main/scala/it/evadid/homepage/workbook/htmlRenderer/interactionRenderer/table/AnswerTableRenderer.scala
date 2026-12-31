package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.table

import it.evadid.core.datastructures.number.NumberMode
import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.StringAsIsCodec
import com.raquo.laminar.keys.HtmlAttr
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionFormat.{AnswerTableInteractionFormat, State}
import it.evadid.homepage.workbook.htmlRenderer.InlineMarkdown
import it.evadid.workbook.interactions.table.*
import it.evadid.workbook.abstractions.grading.AcceptedAnswers
import it.evadid.homepage.webElements.editor.NumberReadingView

case object AnswerTableRenderer extends AnswerView.Factory[AnswerTableInteractionFormat.type, AnswerTableInteraction] {
  private val headerScope = new HtmlAttr[String]("scope", StringAsIsCodec)

  override def answerView(fullInfo: FullInfo, e: AnswerTableInteraction, answer: AnswerBinding[State[AnswerTableInteractionFormat.type]]): AnswerView = {
    val state = answer.answer
    // Cells that a failed check found wrong are marked until the answer changes.
    val wrong = answer.wrongParts

    // A value the cell refuses leaves the answer as it was.
    def write(row: Int, column: Int)(value: String): Unit = state.update(current => e.update(current, row, column, value).getOrElse(current))

    def cell(row: Int, column: Int, config: AnswerTableCell): Element = (config, e.editableIndex(row, column)) match {
      case (editable: EditableTableCell, Some(index)) =>
        val label = fullInfo.signals.textSignal(e.rowLabels(row))
          .combineWith(fullInfo.signals.textSignal(e.columnLabels(column))).map((r, c) => s"$r · $c")
        val valueSignal = state.signal.map(_.values(index))
        val control = if editable.choices.nonEmpty then select(
          aria.label <-- label, value <-- valueSignal,
          onChange.mapToValue --> write(row, column),
          option(value := "", text <-- fullInfo.signals.textSignal(LanguageMapContentId("digitalWorkbooks/tableChoose"))),
          editable.choices.map(choice => option(value := EditableTableCell.choiceValue(choice), text <-- fullInfo.signals.textSignal(choice))))
        else input(typ := "text", aria.label <-- label,
          controlled(value <-- valueSignal, onInput.mapToValue --> write(row, column)))
        val reading = Option.when(editable.expected.exists(AcceptedAnswers.expectsNumber))(NumberReadingView.element(fullInfo, valueSignal, NumberMode.Decimal))
        td(cls("answer-part--wrong") <-- wrong.map(_.contains(index)), control, reading)
      case (FixedTableCell(content), _) => td(InlineMarkdown.element(fullInfo.signals.textSignal(content)))
      case (_: EditableTableCell, None) => td() // never: every editable cell of the table has an index
    }

    val dom = div(cls := "answer-table",
      div(cls := "answer-table__scroll", table(
        caption(InlineMarkdown.element(fullInfo.signals.textSignal(e.caption))),
        thead(tr(th(e.rowHeader.map(id => InlineMarkdown.element(fullInfo.signals.textSignal(id)))),
          e.columnLabels.map(id => th(headerScope := "col", InlineMarkdown.element(fullInfo.signals.textSignal(id)))))),
        tbody(e.rows.zipWithIndex.map((cells, row) => tr(
          th(headerScope := "row", InlineMarkdown.element(fullInfo.signals.textSignal(e.rowLabels(row)))),
          cells.zipWithIndex.map((config, column) => cell(row, column, config)))))
      ))
    )
    AnswerView.Inline(dom)
  }
}
