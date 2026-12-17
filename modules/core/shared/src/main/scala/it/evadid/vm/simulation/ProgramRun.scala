package it.evadid.vm.simulation

import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.core.util.crypto.ContentIdentity
import it.evadid.vm.code.defining.BeCallableReference
import it.evadid.vm.code.errors.BeSourcePlaceholder
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.modules.BeModules
import it.evadid.vm.simulation.data.ListCommand
import it.evadid.vm.simulation.turtle.{TurtleExecutionLimits, TurtleExecutionStatus}
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import upickle.default.*

import scala.util.control.NonFatal

/** One static run of a program on the shared interpreter ([[BeProgramInterpreter]]): where it starts and within which
  * limits. A run is an annotation of the answer
  * ([[it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramRunFormat]]), requested by the graders that
  * judge it ([[it.evadid.workbook.abstractions.annotation.AnnotationRequest.RunProgram]]), so graders asking for the
  * same run share it.
  */
final case class ProgramRunConfig(entry: ProgramEntry = ProgramEntry.Startup,
    limits: TurtleExecutionLimits = TurtleExecutionLimits()) derives ReadWriter {
  /** What a recorded run names its configuration by: the content of the whole configuration. */
  lazy val key: String = ContentIdentity.key(writeJs(this))
}

/** A recorded static run ([[ProgramRunConfig.key]] names it): what graders read of a [[ProgramExecution]], namely its
  * status, the lists a called function received as they are afterwards, the operations on the first one, the return
  * value, how often each callable ran and the turtle commands in order. `unrunnable` is the reason a program could not
  * run at all (it cannot be read, or holds unfinished or unsupported source); its status is then that failure.
  */
final case class ProgramRun(
    run: String,
    unrunnable: Option[String] = None,
    status: TurtleExecutionStatus = TurtleExecutionStatus.Cancelled,
    argumentLists: Vector[Vector[Double]] = Vector.empty,
    listCommands: List[ListCommand] = Nil,
    returnValue: Option[Double] = None,
    executedCalls: Map[BeCallableReference, Int] = Map.empty,
    turtleCommands: List[TurtleCommand[Double]] = Nil
) derives ReadWriter {
  def completed: Boolean = unrunnable.isEmpty && status == TurtleExecutionStatus.Completed

  /** The turtle commands of a completed run; grading callers must not silently accept a partial execution. */
  def completedTurtleCommands: List[TurtleCommand[Double]] = {
    require(unrunnable.isEmpty, s"The program cannot be run: ${unrunnable.get}")
    require(completed, s"Program execution did not complete: $status.")
    turtleCommands
  }
}

object ProgramRun {
  /** Runs `state` as `config` asks; `isCancelled` stops the interpreter. */
  def of(state: ProgrammingState, config: ProgramRunConfig, isCancelled: () => Boolean = () => false): ProgramRun = {
    def unrunnable(reason: String) = ProgramRun(config.key, Some(reason), TurtleExecutionStatus.Failed(reason))

    ProgrammingStateConverter.toBeExpression(state).toEither match {
      case Left(error) => unrunnable(Option(error.getMessage).getOrElse(error.getClass.getSimpleName))
      case Right(program) if program.expression.subtree.exists(_.isInstanceOf[BeSourcePlaceholder]) =>
        unrunnable("The program contains unsupported or unfinished source.")
      case Right(program) =>
        try {
          val execution = BeProgramInterpreter.run(program.expression, config.entry, config.limits, isCancelled)
          ProgramRun(config.key, None, execution.status, execution.argumentLists, execution.listCommands,
            execution.returnValue, execution.executedCalls, execution.moduleCommands(BeModules.Turtle))
        } catch {
          case NonFatal(error) => unrunnable(Option(error.getMessage).getOrElse(error.getClass.getSimpleName))
        }
    }
  }
}
