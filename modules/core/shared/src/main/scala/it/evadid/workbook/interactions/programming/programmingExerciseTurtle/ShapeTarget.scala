package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import it.evadid.vm.execution.{ProgramEngine, ProgramEntry, ProgramRunRequest}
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

  /** The target drawing for a test entering the program at `entry`: a written drawing as it is, else what the sample
    * solution draws from `entry`; a sample solution that does not complete fails it.
    */
  def drawing(execution: ExecutionContextInformation, entry: ProgramEntry): Future[TurtleGraphic] = this match {
    case Drawing(graphic) => Future.successful(graphic)
    case SampleSolution(program) => execution.run(program, ShapeTarget.run(entry))
      .map(run => TurtleGraphic(run.completedTurtleCommands))(using execution.futureExecutionContext)
  }

  /** The sample solution, where the target is its drawing. */
  def sampleSolution: Option[ProgrammingState] = this match {
    case SampleSolution(program) => Some(program)
    case Drawing(_) => None
  }
}

object ShapeTarget {
  /** How a recreate-shape test runs the answer and a sample solution from `entry`: in Pyodide where it can (a call runs
    * on the interpreter, [[it.evadid.workbook.interactions.programming.ProgramTraceAnnotator.unsupported]]).
    */
  def run(entry: ProgramEntry): ProgramRunRequest = ProgramRunRequest(entry, engine = ProgramEngine.PyodideOrStatic)
}
