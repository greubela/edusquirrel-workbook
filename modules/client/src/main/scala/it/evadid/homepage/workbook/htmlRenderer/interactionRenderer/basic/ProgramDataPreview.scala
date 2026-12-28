package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic

import it.evadid.vm.conversion.printing.NumberText
import it.evadid.workbook.interactions.programming.ExerciseDataView

import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.state.Loadable
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.code.eva.program.PreviewRuns
import it.evadid.vm.execution.ProgramRunRecord
import it.evadid.vm.execution.data.SudokuGrid
import it.evadid.vm.execution.{ExecutionOutcome, ProgramValue}
import it.evadid.vm.state.ProgrammingState

import scala.concurrent.ExecutionContext

/**
  * The list or sudoku the exercise's call ([[ExerciseDataView.call]]) passes, as it is afterwards, derived from the
  * central answer state. The call is a preview run of the answer ([[PreviewRuns]]), started once the answer has rested.
  */
final class ProgramDataPreview(state: Signal[ProgrammingState], view: ExerciseDataView, runs: PreviewRuns,
    label: LanguageMapContentId => Signal[String]) extends HtmlAppElement {
  private given ExecutionContext = ExecutionContext.global

  private val executions: Signal[Loadable[ProgramRunRecord]] =
    runs.rendering(state, view.run).result.map(_.flatMap(PreviewRuns.outcome))

  private def listView(values: Vector[Double]): Element =
    ol(cls := "program-data-list", aria.label <-- label(InteractionEditorLabel.ProgramData("List")),
      values.zipWithIndex.map((value, index) =>
        li(cls := "program-data-list__item", span(cls := "program-data-list__value", NumberText(value)),
          span(cls := "program-data-list__index", index.toString))))

  private def sudokuView(grid: SudokuGrid): Element =
    table(cls := "program-data-sudoku", aria.label <-- label(InteractionEditorLabel.ProgramData("Sudoku")),
      tbody(grid.rows.zipWithIndex.map((row, r) => tr(row.zipWithIndex.map { (value, c) =>
        val fixed = grid.givens(r * 9 + c)
        td(cls := s"program-data-sudoku__cell${if fixed then " program-data-sudoku__cell--given" else if value != 0 then " program-data-sudoku__cell--placed" else ""}",
          if value == 0 then "" else value.toString)
      }))))

  private def problem(text: Signal[String]): Element = p(cls := "program-data-preview__problem", role := "status", child.text <-- text)

  override def getDomElement(): Element = div(cls := "program-data-preview",
    child <-- executions.map {
      case Loadable.Pending => p(cls := "program-data-preview__pending", child.text <-- label(InteractionEditorLabel.ProgramData("Running")))
      case failed: Loadable.Failed => problem(PreviewRuns.problem(InteractionEditorLabel.ProgramData("Unavailable"), failed.message, label))
      case Loadable.Ready(execution) => div(
        {
          val after = execution.observations.argumentLists.headOption.getOrElse(Vector.empty)
          view match {
            case _: ExerciseDataView.NumberList => listView(after)
            // Givens are the cells the call received filled.
            case ExerciseDataView.Sudoku(_, arguments) =>
              val puzzle = arguments.collectFirst { case ProgramValue.NumberList(cells) => cells }.getOrElse(Nil)
              sudokuView(SudokuGrid(after.map(value => if value.isWhole && value >= 0 && value <= 9 then value.toInt else 0).padTo(81, 0).take(81),
                puzzle.indices.filter(puzzle(_) != 0).toSet))
          }
        },
        execution.outcome match {
          case ExecutionOutcome.Failed(message) => problem(PreviewRuns.problem(InteractionEditorLabel.ProgramData("Failed"), message, label))
          case ExecutionOutcome.LimitExceeded => problem(label(InteractionEditorLabel.ProgramData("Limit")))
          // A run that cannot start shows as unavailable ([[PreviewRuns.outcome]]); a static run has no time limit.
          case _ => emptyNode
        })
    })
}
