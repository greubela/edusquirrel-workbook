package it.evadid.vm.execution

import it.evadid.vm.code.defining.BeCallableReference
import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.conversion.layer.{Messages, StructurePath}
import it.evadid.vm.execution.data.ListCommand
import it.evadid.vm.execution.python.ProgramStep
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.vm.modules.{BeModule, BeModules}
import upickle.default.*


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
  def failure: Option[MessageText] = ProgramExecutionRecord.failure(outcome)

  /** Every call of `module` the log holds, typed: `commands(BeModules.Turtle)` gives the turtle commands. */
  def commands[C](module: BeModule[C]): Vector[C] = log.moduleCommands.flatMap(module.command)

  def turtleCommands: List[TurtleCommand[Double]] = commands(BeModules.Turtle).toList

  /** The turtle commands of a completed run; grading callers must not silently accept a partial execution. */
  def completedTurtleCommands: List[TurtleCommand[Double]] = {
    require(completed, s"Program execution did not complete: ${failure.fold("")(_.technical)}")
    turtleCommands
  }
}

object ProgramExecutionRecord {
  /** The reason a run that ended with `outcome` did not complete, for any engine: the program's error as it raised it.
    * Previews word an incomplete run their own way, naming the call they ran
    * (the client's `PreviewRuns.incomplete`).
    */
  def failure(outcome: ExecutionOutcome): Option[MessageText] = outcome match {
    case ExecutionOutcome.Completed => None
    case ExecutionOutcome.Unrunnable(reason) => Some(reason)
    case ExecutionOutcome.Failed(error) => Some(MessageText.Untranslated(error))
    case ExecutionOutcome.TimedOut(reason) => Some(reason)
    case ExecutionOutcome.LimitExceeded => Some(Messages("RunLimitExceeded"))
    case ExecutionOutcome.Cancelled => Some(Messages("RunCancelled"))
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

/** A recorded run of a program, by any engine: a run with its console log, or a run that also recorded states
  * of the program's calls and variables ([[ProgramRunRequest.recording]]). A running run's parts are
  * [[ExecutionOutcome.Cancelled]] until it ends.
  */
sealed trait ProgramRunRecord extends ProgramExecutionRecord {
  /** The engine that ran it ([[ProgramEngine.Static]] or [[ProgramEngine.Pyodide]]), which a request of
    * [[ProgramEngine.PyodideOrStatic]] leaves open.
    */
  def ranOn: ProgramEngine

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
      log: ProgramLog = ProgramLog.empty, observations: RunObservations = RunObservations.none,
      ranOn: ProgramEngine = ProgramEngine.Static) extends ProgramRunRecord
    derives ReadWriter

  /** `start` is what was logged before the first line ran; everything a run logged belongs to exactly one place, so the
    * state before a step derives from the steps before it ([[logBefore]], [[turtleCommandsBefore]]). The last step of a
    * run that ended, also by an error, is its final state ([[ProgramStep.ended]]).
    */
  final case class Stepped(request: ProgramRunRequest, outcome: ExecutionOutcome = ExecutionOutcome.Cancelled,
      start: Vector[ProgramLogEvent] = Vector.empty, steps: Vector[ProgramStep] = Vector.empty,
      ranOn: ProgramEngine = ProgramEngine.Static) extends ProgramRunRecord
    derives ReadWriter {
    def log: ProgramLog = ProgramLog(start ++ steps.flatMap(_.log))

    def observations: RunObservations = RunObservations.none

    /** What the run logged before step `index` ran. */
    def logBefore(index: Int): Vector[ProgramLogEvent] = start ++ steps.take(index).flatMap(_.log)

    /** The turtle commands issued before step `index` ran. */
    def turtleCommandsBefore(index: Int): Vector[TurtleCommand[Double]] =
      ProgramLog(logBefore(index)).moduleCommands.flatMap(BeModules.Turtle.command)
  }

  /** The record of a run of `request` before anything arrived: stepped where the request records states. */
  def empty(request: ProgramRunRequest): ProgramRunRecord =
    if request.recording == ProgramRecording.Log then Console(request) else Stepped(request)

  /** The record of a run of `request` that logged `log` and ended with `outcome`: a stepped run's [[ProgramLogEntry.Step]]
    * entries start its steps, which the entries after them belong to.
    */
  def of(request: ProgramRunRequest, log: Seq[ProgramLogEvent], outcome: ExecutionOutcome = ExecutionOutcome.Completed,
      ranOn: ProgramEngine = ProgramEngine.Static): ProgramRunRecord =
    if request.recording == ProgramRecording.Log then Console(request, outcome, ProgramLog(log.toVector), ranOn = ranOn)
    else {
      val (start, steps) = log.foldLeft((Vector.empty[ProgramLogEvent], Vector.empty[ProgramStep])) {
        case ((start, steps), ProgramLogEvent(_, ProgramLogEntry.Step(step))) => (start, steps :+ step)
        case ((start, steps), event) => steps.lastOption.fold((start :+ event, steps))(last => (start, steps.init :+ last.copy(log = last.log :+ event)))
      }
      Stepped(request, outcome, start, steps, ranOn)
    }

  given ReadWriter[ProgramRunRecord] = macroRW
}
