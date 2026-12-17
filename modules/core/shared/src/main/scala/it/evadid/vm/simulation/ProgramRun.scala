package it.evadid.vm.simulation

import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.code.defining.BeCallableReference
import it.evadid.vm.code.errors.BeExpressionUnparsable
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.modules.{BeModules, ModuleCommand, SystemCommand}
import it.evadid.vm.simulation.data.ListCommand
import it.evadid.vm.simulation.python.{ProgramLogEvent, ProgramLogKind, PythonConsoleProgram}
import it.evadid.vm.simulation.turtle.{TurtleExecutionLimits, TurtleExecutionStatus}
import it.evadid.workbook.interactions.programming.ProgramTraceAnnotator
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import upickle.default.*

import java.time.Instant
import scala.util.control.NonFatal

/** One static run of a program on the shared interpreter ([[BeProgramInterpreter]]): where it starts and within which
  * limits. A startup run starts at the main method `main`, none for the program's first one
  * ([[ProgramTraceAnnotator.startMain]]); a call ignores it. A run is an annotation of the answer
  * ([[it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramRunFormat]]): Eva's static Run requests the
  * startup run, graders the runs they judge ([[it.evadid.workbook.abstractions.annotation.AnnotationRequest.RunProgram]]),
  * so all that ask for the same run share it.
  */
final case class ProgramRunConfig(entry: ProgramEntry = ProgramEntry.Startup,
    limits: TurtleExecutionLimits = TurtleExecutionLimits(), main: Option[StructurePath] = None) derives ReadWriter {
  /** This configuration as a run of `state` records it: a startup run names its main method only when it is not the
    * program's first, a call none, so equal runs have equal configurations.
    */
  def normalized(state: ProgrammingState): ProgramRunConfig = entry match {
    case ProgramEntry.Startup => copy(main = main.filterNot(ProgramTraceAnnotator.startMain(state).contains))
    case _: ProgramEntry.Call => copy(main = None)
  }
}

/** A recorded static run of its configuration `run`: its status, the lists a called function received as they are
  * afterwards, the operations on the first one, the return value, how often each callable ran and the calls of
  * predefined modules in program order (what it printed and drew). `unrunnable` is the reason a program could not run
  * at all (it cannot be read, holds unfinished source or starts at a main method it does not have); its status is then
  * that failure. Unsupported source stops a run where it is reached.
  */
final case class ProgramRun(
    run: ProgramRunConfig,
    unrunnable: Option[String] = None,
    status: TurtleExecutionStatus = TurtleExecutionStatus.Cancelled,
    argumentLists: Vector[Vector[Double]] = Vector.empty,
    listCommands: List[ListCommand] = Nil,
    returnValue: Option[Double] = None,
    executedCalls: Map[BeCallableReference, Int] = Map.empty,
    recorded: List[ModuleCommand] = Nil
) derives ReadWriter {
  def completed: Boolean = unrunnable.isEmpty && status == TurtleExecutionStatus.Completed

  /** Why the run did not complete, none for a completed run. */
  def failure: Option[String] = unrunnable.orElse(status match {
    case TurtleExecutionStatus.Completed => None
    case TurtleExecutionStatus.Failed(reason) => Some(reason)
    case TurtleExecutionStatus.LimitExceeded => Some(ProgramRun.limitExceeded)
    case TurtleExecutionStatus.Cancelled => Some(ProgramRun.cancelled)
  })

  def turtleCommands: List[TurtleCommand[Double]] = recorded.flatMap(BeModules.Turtle.command)

  /** The turtle commands of a completed run; grading callers must not silently accept a partial execution. */
  def completedTurtleCommands: List[TurtleCommand[Double]] = {
    require(unrunnable.isEmpty, s"The program cannot be run: ${unrunnable.getOrElse("")}")
    require(completed, s"Program execution did not complete: $status.")
    turtleCommands
  }

  /** The console log of the run, logged `at`: what it printed and its turtle commands as calls, e.g.
    * `Turtle -> forward(100)`.
    */
  def log(at: Instant): Vector[ProgramLogEvent] = recorded.map {
    case ModuleCommand.System(SystemCommand.PrintToOut(text)) => ProgramLogEvent(at, ProgramLogKind.Output, text)
    case ModuleCommand.System(SystemCommand.PrintToErr(text)) => ProgramLogEvent(at, ProgramLogKind.Error, text)
    case ModuleCommand.Turtle(command) => ProgramLogEvent(at, ProgramLogKind.Call,
      ProgramLogEvent.callMessage(PythonConsoleProgram.turtleReceiver, ProgramRun.call(command)))
  }.filterNot(event => event.kind != ProgramLogKind.Call && event.message.isEmpty).toVector
}

object ProgramRun {
  /** Runs `state` as `config` asks ([[ProgramRunConfig.normalized]]); `isCancelled` stops the interpreter. */
  def of(state: ProgrammingState, config: ProgramRunConfig, isCancelled: () => Boolean = () => false): ProgramRun = {
    val run = config.normalized(state)

    def unrunnable(reason: String) = ProgramRun(run, Some(reason), TurtleExecutionStatus.Failed(reason))

    ProgramAnalysis.expression(state, run.main) match {
      case Left(reason) => unrunnable(reason)
      // As a compiler would, a run refuses unfinished source; unsupported source stops it only where it is reached.
      case Right(program) if program.expression.subtree.exists(_.isInstanceOf[BeExpressionUnparsable]) =>
        unrunnable("The program contains unfinished source.")
      case Right(program) =>
        try {
          val execution = BeProgramInterpreter.run(program.expression, run.entry, run.limits, isCancelled)
          ProgramRun(run, None, execution.status, execution.argumentLists, execution.listCommands,
            execution.returnValue, execution.executedCalls, execution.recorded)
        } catch {
          case NonFatal(error) => unrunnable(Option(error.getMessage).getOrElse(error.getClass.getSimpleName))
        }
    }
  }

  /** The reason recorded for a run that exceeded the interpreter's limits ([[TurtleExecutionLimits]]). */
  val limitExceeded: String = s"The program exceeded the limits of the static run (e.g. ${TurtleExecutionLimits().maxSteps} steps) and was stopped."

  private val cancelled = "The static run was cancelled."

  /** A turtle command as Python's console shows its call: `forward(100)`, `color('red')`. */
  private[vm] def call(command: TurtleCommand[Double]): String =
    s"${command.name.universalInterpretation()}(${(command.args.map(number) ++ command.stringArgs.map(text)).mkString(", ")})"

  private def number(value: Double): String =
    if value.isWhole && value.abs < 1e15 then value.toLong.toString else value.toString

  private def text(value: String): String = "'" + value.replace("\\", "\\\\").replace("'", "\\'") + "'"
}
