package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import it.evadid.vm.execution.{ProgramEntry, ProgramRunRequest}
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.ExecutionContextInformation
import upickle.default.ReadWriter
import upickle.implicits.key

import scala.concurrent.Future

/** The drawing a recreate-shape exercise asks for ([[RecreateShapeGrader]]): one written into the workbook, or what its
  * sample solution draws, which runs when the drawing is needed ([[it.evadid.workbook.interactions.programming.forms.ProgramForms.run]]), not when the
  * workbook is built; or, for a free drawing, none: any drawing that draws a line will do.
  */
enum ShapeTarget derives ReadWriter {
  @key("Drawing") case Drawing(graphic: TurtleGraphic)
  @key("SampleSolution") case SampleSolution(program: ProgrammingState)
  @key("AnyDrawing") case AnyDrawing

  /** The target drawing for a test entering the program at `entry` with the input `lines`: a written drawing as it is,
    * else what the sample solution draws so; a sample solution that does not complete fails it. A free drawing has none.
    */
  def drawing(execution: ExecutionContextInformation, entry: ProgramEntry, lines: Seq[String] = Nil): Option[Future[TurtleGraphic]] = this match {
    case Drawing(graphic) => Some(Future.successful(graphic))
    case SampleSolution(program) => Some(execution.programs.run(program, ProgramRunRequest.graded(entry, lines))
      .map(run => TurtleGraphic(run.completedTurtleCommands))(using execution.futureExecutionContext))
    case AnyDrawing => None
  }

  /** Whether there is a drawing to recreate: a free drawing has none. */
  def hasDrawing: Boolean = this != AnyDrawing

  /** The sample solution, where the target is its drawing. */
  def sampleSolution: Option[ProgrammingState] = this match {
    case SampleSolution(program) => Some(program)
    case Drawing(_) | AnyDrawing => None
  }
}
