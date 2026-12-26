package it.evadid.vm.execution

import it.evadid.core.util.io.JsonText
import it.evadid.vm.code.defining.BeCallableReference
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.execution.data.ListCommand
import it.evadid.vm.execution.python.ProgramStep
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.vm.modules.{BeModule, BeModules}
import it.evadid.vm.state.GdpDeployedProgram
import upickle.default.*

import scala.util.Try

/** What every recorded run of a program shares, whatever engine ran it and whether it recorded steps
  * ([[ProgramRunRecord]]): what it was asked to run (with its entry resolved, [[RunnableProgram.of]]), how it ended and
  * its log, which a console shows alike for each.
  */
trait ProgramExecutionRecord {
  def request: ProgramRunRequest

  def outcome: ExecutionOutcome

  def log: ProgramLog

  /** What the static interpreter observes of a run besides its log ([[RunObservations]]); nothing for Pyodide. */
  def observations: RunObservations

  def entry: ProgramEntry = request.entry

  /** The main method the run started at, none for a call or a program without one. */
  def main: Option[StructurePath] = entry match {
    case ProgramEntry.Startup(main) => main
    case _: ProgramEntry.Call => None
  }

  def completed: Boolean = outcome == ExecutionOutcome.Completed

  /** Why the run did not complete, none for a completed run. */
  def failure: Option[String] = ProgramExecutionRecord.failure(outcome)

  /** Every call of `module` the log holds, typed: `commands(BeModules.Turtle)` gives the turtle commands. */
  def commands[C](module: BeModule[C]): Vector[C] = log.moduleCommands.flatMap(module.command)

  def turtleCommands: List[TurtleCommand[Double]] = commands(BeModules.Turtle).toList

  /** The turtle commands of a completed run with its whole log; grading callers must not silently accept a partial
    * execution.
    */
  def completedTurtleCommands: List[TurtleCommand[Double]] = {
    require(completed && log.complete, s"Program execution did not complete: ${failure.getOrElse("entries were omitted")}")
    turtleCommands
  }
}

object ProgramExecutionRecord {
  /** The reason a run that ended with `outcome` did not complete, in words for any engine. */
  def failure(outcome: ExecutionOutcome): Option[String] = outcome match {
    case ExecutionOutcome.Completed => None
    case ExecutionOutcome.Unrunnable(reason) => Some(reason)
    case ExecutionOutcome.Failed(reason) => Some(reason)
    case ExecutionOutcome.TimedOut(reason) => Some(reason)
    case ExecutionOutcome.LimitExceeded => Some("The program exceeded its limits and was stopped.")
    case ExecutionOutcome.Cancelled => Some("The run was stopped.")
  }
}

/** What the static interpreter observes of a run besides its log: the lists a called function received as they are
  * afterwards, the operations on the first one, the return value and how often each callable ran.
  */
final case class RunObservations(argumentLists: Vector[Vector[Double]] = Vector.empty, listCommands: List[ListCommand] = Nil,
    returnValue: Option[Double] = None, executedCalls: Map[BeCallableReference, Int] = Map.empty) derives ReadWriter

object RunObservations {
  val none: RunObservations = RunObservations()
}

/** A recorded run of a program, by any engine: a run with its console log, or a run that also recorded each line it ran
  * with the program's calls and their variables ([[ProgramRunRequest.recordSteps]]). A running run's parts are
  * [[ExecutionOutcome.Cancelled]] until it ends.
  */
sealed trait ProgramRunRecord extends ProgramExecutionRecord {
  /** This record followed by `part`, a later part of the same run; the part says what ran and how it ended so far. What
    * a stepped part logged before its first step belongs to this record's last step.
    */
  def followedBy(part: ProgramRunRecord): ProgramRunRecord = (this, part) match {
    case (run: ProgramRunRecord.Console, next: ProgramRunRecord.Console) => next.copy(log = run.log.followedBy(next.log))
    case (run: ProgramRunRecord.Stepped, next: ProgramRunRecord.Stepped) =>
      val joined = run.steps.lastOption.fold(run.copy(start = run.start ++ next.start))(last =>
        run.copy(steps = run.steps.init :+ last.copy(log = last.log ++ next.start)))
      next.copy(start = joined.start, steps = joined.steps ++ next.steps)
    case _ => part
  }
}

object ProgramRunRecord {
  final case class Console(request: ProgramRunRequest, outcome: ExecutionOutcome = ExecutionOutcome.Cancelled,
      log: ProgramLog = ProgramLog.empty, observations: RunObservations = RunObservations.none) extends ProgramRunRecord
    derives ReadWriter

  /** `start` is what was logged before the first line ran; everything a run logged belongs to exactly one place, so the
    * state before a step derives from the steps before it ([[logBefore]], [[turtleCommandsBefore]]). The last step of a
    * run that ended, also by an error, is its final state ([[ProgramStep.ended]]).
    */
  final case class Stepped(request: ProgramRunRequest, outcome: ExecutionOutcome = ExecutionOutcome.Cancelled,
      start: Vector[ProgramLogEvent] = Vector.empty, steps: Vector[ProgramStep] = Vector.empty) extends ProgramRunRecord
    derives ReadWriter {
    def log: ProgramLog = ProgramLog(start ++ steps.flatMap(_.log))

    def observations: RunObservations = RunObservations.none

    /** What the run logged before step `index` ran. */
    def logBefore(index: Int): Vector[ProgramLogEvent] = start ++ steps.take(index).flatMap(_.log)

    /** The turtle commands issued before step `index` ran. */
    def turtleCommandsBefore(index: Int): Vector[TurtleCommand[Double]] =
      ProgramLog(logBefore(index)).moduleCommands.flatMap(BeModules.Turtle.command)
  }

  /** The record of a run of `request` before anything arrived: stepped where the request records steps. */
  def empty(request: ProgramRunRequest): ProgramRunRecord =
    if request.recordSteps then Stepped(request) else Console(request)

  /** The record of a run of `request` that logged `log` and ended with `outcome`: a stepped run's [[ProgramLogEntry.Step]]
    * entries start its steps, which the entries after them belong to; a console log keeps its latest entries
    * ([[ProgramLog.appended]]).
    */
  def of(request: ProgramRunRequest, log: Seq[ProgramLogEvent], outcome: ExecutionOutcome = ExecutionOutcome.Completed): ProgramRunRecord =
    if !request.recordSteps then Console(request, outcome, ProgramLog.empty.appended(log))
    else {
      val (start, steps) = log.foldLeft((Vector.empty[ProgramLogEvent], Vector.empty[ProgramStep])) {
        case ((start, steps), ProgramLogEvent(_, ProgramLogEntry.Step(step))) => (start, steps :+ step)
        case ((start, steps), event) => steps.lastOption.fold((start :+ event, steps))(last => (start, steps.init :+ last.copy(log = last.log :+ event)))
      }
      Stepped(request, outcome, start, steps)
    }

  /** Writes and reads the current schema, or else a run written by the version deployed for the GdP course
    * ([[GdpDeployedProgram.programTrace]]).
    */
  given ReadWriter[ProgramRunRecord] = {
    val current: ReadWriter[ProgramRunRecord] = macroRW
    readwriter[ujson.Value].bimap(writeJs(_)(using current), json => Try(JsonText.read[ProgramRunRecord](json)(using current)).fold(failure =>
      GdpDeployedProgram.programTrace(json).getOrElse(throw failure), identity))
  }
}
