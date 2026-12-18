package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic

import it.evadid.workbook.interactions.programming.ExerciseDataView

import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.PreviewRuns
import it.evadid.vm.simulation.ProgramRun
import it.evadid.vm.simulation.data.{ProgramArgument, SudokuGrid}
import it.evadid.vm.simulation.turtle.TurtleExecutionStatus
import it.evadid.vm.state.ProgrammingState

import scala.concurrent.ExecutionContext

/**
  * The list or sudoku the exercise's call ([[ExerciseDataView.call]]) passes, as it is afterwards, derived from the
  * central answer state. The call is a preview run of the answer ([[PreviewRuns]]), started once the answer has rested.
  */
final class ProgramDataPreview(state: Signal[ProgrammingState], view: ExerciseDataView, runs: PreviewRuns,
    label: LanguageMapContentId => Signal[String]) extends HtmlAppElement {
  private given ExecutionContext = ExecutionContext.global

  private val executions: Signal[Option[Either[String, ProgramRun]]] =
    runs.rendering(state, view.run).result.map(_.map(PreviewRuns.outcome))

  private def listView(values: Vector[Double]): Element =
    ol(cls := "program-data-list", aria.label <-- label(InteractionEditorLabel.ProgramData("List")),
      values.zipWithIndex.map((value, index) =>
        li(cls := "program-data-list__item", span(cls := "program-data-list__value", if value.isWhole then value.toLong.toString else value.toString),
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
      case None => p(cls := "program-data-preview__pending", child.text <-- label(InteractionEditorLabel.ProgramData("Running")))
      case Some(Left(message)) => problem(label(InteractionEditorLabel.ProgramData("Unavailable")).map(prefix => s"$prefix $message"))
      case Some(Right(execution)) => div(
        {
          val after = execution.argumentLists.headOption.getOrElse(Vector.empty)
          view match {
            case _: ExerciseDataView.NumberList => listView(after)
            // Givens are the cells the call received filled.
            case ExerciseDataView.Sudoku(_, arguments) =>
              val puzzle = arguments.collectFirst { case ProgramArgument.NumberList(cells) => cells }.getOrElse(Nil)
              sudokuView(SudokuGrid(after.map(value => if value.isWhole && value >= 0 && value <= 9 then value.toInt else 0).padTo(81, 0).take(81),
                puzzle.indices.filter(puzzle(_) != 0).toSet))
          }
        },
        execution.status match {
          case TurtleExecutionStatus.Completed => emptyNode
          case TurtleExecutionStatus.Failed(message) => problem(label(InteractionEditorLabel.ProgramData("Failed")).map(prefix => s"$prefix $message"))
          case TurtleExecutionStatus.LimitExceeded => problem(label(InteractionEditorLabel.ProgramData("Limit")))
          case TurtleExecutionStatus.Cancelled => emptyNode
        })
    })
}
