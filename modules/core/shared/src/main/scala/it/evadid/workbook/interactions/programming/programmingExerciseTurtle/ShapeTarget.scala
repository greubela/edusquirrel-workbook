package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import it.evadid.vm.execution.{ProgramEntry, ProgramRunRequest}
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.ExecutionContextInformation
import upickle.default.ReadWriter
import upickle.implicits.key

import scala.concurrent.Future

/** The drawing a recreate-shape exercise asks for ([[RecreateShapeGrader]]): one written into the workbook, or what its
  * sample solution draws, which runs when the drawing is needed ([[ExecutionContextInformation.run]]), not when the
  * workbook is built.
  */
enum ShapeTarget derives ReadWriter {
  @key("Drawing") case Drawing(graphic: TurtleGraphic)
  @key("SampleSolution") case SampleSolution(program: ProgrammingState)

  /** The target drawing for a test entering the program at `entry` with the input `lines`: a written drawing as it is,
    * else what the sample solution draws so; a sample solution that does not complete fails it.
    */
  def drawing(execution: ExecutionContextInformation, entry: ProgramEntry, lines: Seq[String] = Nil): Future[TurtleGraphic] = this match {
    case Drawing(graphic) => Future.successful(graphic)
    case SampleSolution(program) => execution.run(program, ProgramRunRequest.graded(entry, lines))
      .map(run => TurtleGraphic(run.completedTurtleCommands))(using execution.futureExecutionContext)
  }

  /** The sample solution, where the target is its drawing. */
  def sampleSolution: Option[ProgrammingState] = this match {
    case SampleSolution(program) => Some(program)
    case Drawing(_) => None
  }
}
