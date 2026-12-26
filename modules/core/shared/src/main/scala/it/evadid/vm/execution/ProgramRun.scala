package it.evadid.vm.execution

import it.evadid.vm.conversion.printing.NumberText
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.code.defining.BeCallableReference
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.modules.{BeModules, ModuleCommand, SystemCommand}
import it.evadid.vm.execution.data.ListCommand
import it.evadid.vm.execution.python.{ProgramLogEvent, ProgramLogKind, PythonConsoleProgram}

import it.evadid.vm.state.ProgrammingState
import upickle.default.*

import java.time.Instant
import scala.util.control.NonFatal

/** A recorded static run of `request` on the shared interpreter ([[BeProgramInterpreter]]): how it ended, the lists a
  * called function received as they are afterwards, the operations on the first one, the return value, how often each
  * callable ran and the calls of predefined modules in program order (what it printed and drew). A program that cannot
  * be read or starts at a main method it does not have is [[ExecutionOutcome.Unrunnable]]. Unsupported and unfinished
  * source stop a run where it reaches them (decision D7 of docs/architecture/messages.md). A run is an annotation of the answer
  * ([[it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramRunFormat]]): Eva's static Run requests the
  * startup run, graders the runs they judge, so all that ask for the same run share it.
  */
final case class ProgramRun(
    request: ProgramRunRequest,
    outcome: ExecutionOutcome = ExecutionOutcome.Cancelled,
    argumentLists: Vector[Vector[Double]] = Vector.empty,
    listCommands: List[ListCommand] = Nil,
    returnValue: Option[Double] = None,
    executedCalls: Map[BeCallableReference, Int] = Map.empty,
    recorded: List[ModuleCommand] = Nil
) extends ProgramExecutionRecord derives ReadWriter {
  def entry: ProgramEntry = request.entry

  override def failure: Option[String] = outcome match {
    case ExecutionOutcome.LimitExceeded => Some(ProgramRun.limitExceeded)
    case ExecutionOutcome.Cancelled => Some(ProgramRun.cancelled)
    case _ => ProgramExecutionRecord.failure(outcome)
  }

  def turtleCommands: List[TurtleCommand[Double]] = recorded.flatMap(BeModules.Turtle.command)

  /** The turtle commands of a completed run; grading callers must not silently accept a partial execution. */
  def completedTurtleCommands: List[TurtleCommand[Double]] = {
    require(completed, s"Program execution did not complete: ${failure.getOrElse("")}")
    turtleCommands
  }

  /** The console log of the run: what it printed and its turtle commands as calls, e.g. `Turtle -> forward(100)`. A
    * static run records no times; its entries carry the start of the epoch, and a console shows the time the record
    * holds.
    */
  def log: Vector[ProgramLogEvent] = log(Instant.EPOCH)

  /** [[log]] with its entries logged `at`. */
  def log(at: Instant): Vector[ProgramLogEvent] = recorded.map {
    case ModuleCommand.System(SystemCommand.PrintToOut(text)) => ProgramLogEvent(at, ProgramLogKind.Output, text)
    case ModuleCommand.System(SystemCommand.PrintToErr(text)) => ProgramLogEvent(at, ProgramLogKind.Error, text)
    case ModuleCommand.Turtle(command) => ProgramLogEvent(at, ProgramLogKind.Call,
      ProgramLogEvent.callMessage(PythonConsoleProgram.turtleReceiver, ProgramRun.call(command)))
  }.filterNot(event => event.kind != ProgramLogKind.Call && event.message.isEmpty).toVector
}

object ProgramRun {
  /** Runs `state` as `request` asks, recorded with its entry resolved ([[RunnableProgram.of]]); `isCancelled` stops
    * the interpreter.
    */
  def of(state: ProgrammingState, request: ProgramRunRequest = ProgramRunRequest(), isCancelled: () => Boolean = () => false): ProgramRun = {
    val runnable = RunnableProgram.of(state, request.entry)
    val run = runnable.request(request)

    def unrunnable(reason: String) = ProgramRun(run, ExecutionOutcome.Unrunnable(reason))

    runnable.expression match {
      case Left(reason) => unrunnable(reason)
      case Right(program) =>
        try {
          val execution = BeProgramInterpreter.run(program.expression, run.entry, run.limits, isCancelled)
          ProgramRun(run, execution.status, execution.argumentLists, execution.listCommands,
            execution.returnValue, execution.executedCalls, execution.recorded)
        } catch {
          case NonFatal(error) => unrunnable(Option(error.getMessage).getOrElse(error.getClass.getSimpleName))
        }
    }
  }

  /** The reason recorded for a run that exceeded the interpreter's limits ([[ExecutionLimits]]). */
  val limitExceeded: String = s"The program exceeded the limits of the static run (e.g. ${ExecutionLimits().maxSteps} steps) and was stopped."

  private[vm] val cancelled = "The static run was cancelled."

  /** A turtle command as Python's console shows its call: `forward(100)`, `color('red')`. */
  private[vm] def call(command: TurtleCommand[Double]): String =
    s"${command.name.universalInterpretation()}(${(command.args.map(NumberText(_)) ++ command.stringArgs.map(text)).mkString(", ")})"

  private def text(value: String): String = "'" + value.replace("\\", "\\\\").replace("'", "\\'") + "'"
}
