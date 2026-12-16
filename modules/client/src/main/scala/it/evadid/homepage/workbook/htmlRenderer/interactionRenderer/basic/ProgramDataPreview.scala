package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic

import it.evadid.workbook.interactions.programming.ExerciseDataView

import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.simulation.ProgramExecution
import it.evadid.vm.simulation.data.{ProgramArgument, SudokuGrid}
import it.evadid.vm.simulation.turtle.TurtleExecutionStatus

import it.evadid.workbook.interactions.programming.state.ProgrammingState

import scala.concurrent.{ExecutionContext, Future}
import scala.util.control.NonFatal
import it.evadid.vm.code.errors.BeSourcePlaceholder

/**
  * The list or sudoku the exercise's call ([[ExerciseDataView.call]]) passes, as it is afterwards, derived from the
  * central answer state. Runs are debounced and computed in a Future, so typing stays responsive.
  */
final class ProgramDataPreview(state: Var[ProgrammingState], view: ExerciseDataView, label: LanguageMapContentId => Signal[String]) extends HtmlAppElement {
  private given ExecutionContext = ExecutionContext.global

  private def run(value: ProgrammingState): Either[String, ProgramExecution] =
    ProgrammingStateConverter.toBeExpression(value).toEither.left.map(_.getMessage).flatMap { program =>
      try {
        if program.expression.subtree.exists(_.isInstanceOf[BeSourcePlaceholder]) then
          Left("The program contains unsupported or unfinished source.")
        else Right(program.execute(view.call))
      }
      catch {
        case NonFatal(error) => Left(Option(error.getMessage).getOrElse(error.getClass.getSimpleName))
      }
    }

  private val executions: Signal[Option[Either[String, ProgramExecution]]] =
    state.signal.changes.debounce(300).toSignal(state.now())
      .flatMapSwitch(value => Signal.fromFuture(Future(run(value))))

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
