package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.distribution.command.{ExecutionProgress, ExecutionTimedOut}
import it.evadid.core.util.error.{FailureCause, SerializedException}
import it.evadid.vm.worker.WorkerCommands
import it.evadid.vm.worker.WorkerCommands.{RunProgramRequest, RunProgramResult}
import it.evadid.vm.execution.python.PythonConsoleProgram
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackRunningBehavior, IsolatedExecution}
import it.evadid.workbook.abstractions.annotation.WorkbookInteractionAnnotator
import it.evadid.workbook.abstractions.feedback.FeedbackRun
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.execution.{ExecutionOutcome, ModuleInputs, ProgramEngine, ProgramEntry, ProgramLogEntry, ProgramLogEvent, ProgramRunRecord, ProgramRunRequest, RunnableProgram}
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}

import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.FiniteDuration
import java.time.Instant

object ProgramTraceAnnotator {
  /** The runs a programming exercise offers ([[ProgramRunAnnotator]]): by any engine, the learner's own run also after
    * each change of at least MINOR importance; a run in Pyodide records steps when its request asks.
    */
  def all: List[WorkbookInteractionAnnotator[ProgrammingState, ?]] =
    List(ProgramRunAnnotator(runningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR))

  private[programming] val onlyPythonSteps = "Only Python programs run line by line."
  private[programming] val noObservations = "Pyodide observes no argument lists, list operations or calls."
  private[programming] val noCalls = "Pyodide runs a program from its start only, not a single function."
  private[programming] val noArduino = "Pyodide has no Arduino library yet and gives modules no inputs."

  /** Why Pyodide cannot run `run` of `state`, none where it can: steps only of Python as written, whose lines are the
    * student's ([[runsAsWritten]]); no observations ([[ProgramRunRequest.observe]]); no call of a single function.
    */
  def unsupported(state: ProgrammingState, run: ProgramRunRequest): Option[String] =
    if run.recordSteps && !runsAsWritten(state) then Some(onlyPythonSteps)
    else if run.observe then Some(noObservations)
    else if run.inputs != ModuleInputs.none || state.availableDependencies.contains(KnownDependencies.arduino) then Some(noArduino)
    else run.entry match {
      case _: ProgramEntry.Call => Some(noCalls)
      case _ => None
    }

  /** A Pyodide run where no worker of its own is available, a failure of the execution itself. */
  private[programming] def noWorker: FeedbackRun[ProgramRunRecord] = FeedbackRun(Future.failed(SerializedException.failed(FailureCause.Unavailable,
    "Programs run only where a worker of their own is available")), () => ())

  /** Runs `state` as `run` asks in Pyodide ([[RunProgramRequest.python]]) on `isolated`, a worker of its own
    * ([[ExecutionContextInformation.isolatedExecution]]) within the request's time limit, which stopping terminates and
    * which is released before the result is known. The record holds the run's log after the notes on its start
    * ([[RunnableProgram.startNotes]]); parts go to `partial` as they arrive. A program that cannot start, raises an
    * error ([[failed]]), exceeds its limits or runs out of time ends the annotation with what it logged so far
    * ([[FeedbackRun.Ended]]), its log as the parts it sent; only a failure of the execution itself fails it.
    */
  private[programming] def runInPyodide(state: ProgrammingState, run: ProgramRunRequest, execution: ExecutionContextInformation,
      isolated: IsolatedExecution, partial: ProgramRunRecord => Unit): FeedbackRun[ProgramRunRecord] = {
        given ExecutionContext = execution.futureExecutionContext

        val asWritten = runsAsWritten(state)

        // A call's line is the learner's only in Python as written; other programs run as printed Python.
        def sited(event: ProgramLogEvent) = event.entry match {
          case ProgramLogEntry.Module(command, Some(_)) if !asWritten => event.copy(entry = ProgramLogEntry.Module(command))
          case _ => event
        }

        def of(log: Seq[ProgramLogEvent], outcome: ExecutionOutcome) = ProgramRunRecord.of(run, log.map(sited), outcome, ProgramEngine.Pyodide)

        val notes = RunnableProgram.of(state, run.entry).startNotes(Instant.now())
        val running = ExecutionOutcome.Cancelled
        // The notes are the first part, so that each part holds only what arrived since the one before.
        if notes.nonEmpty then partial(of(notes, running))
        val ran = WorkerCommands.runProgram.sendCommandTo(isolated.client,
          RunProgramRequest(state, run),
          progress = ExecutionProgress.of[Seq[ProgramLogEvent]](entries => partial(of(entries, running)))).map(_.result).flatMap {
          case RunProgramResult.Unrunnable(reason) => Future.failed(FeedbackRun.Ended(of(Nil, ExecutionOutcome.Unrunnable(reason))))
          case RunProgramResult.Ran(log, ExecutionOutcome.Completed) => Future.successful(of(notes ++ log, ExecutionOutcome.Completed))
          case RunProgramResult.Ran(log, ExecutionOutcome.Failed(traceback)) =>
            Future.failed(FeedbackRun.Ended(of(Nil, ExecutionOutcome.Failed(programError(traceback, runsAsWritten(state)).getOrElse(traceback)))))
          case RunProgramResult.Ran(_, outcome) => Future.failed(FeedbackRun.Ended(of(Nil, outcome)))
        }
        val result = ran.transform { outcome =>
          // The worker is released before the result is known.
          isolated.close()
          outcome.recover {
            case ended: FeedbackRun.Ended[?] => throw ended
            case stopped: ExecutionTimedOut => throw FeedbackRun.Ended(of(Nil, ExecutionOutcome.TimedOut(timedOut(stopped.limit))))
            case failure => programError(failure, runsAsWritten(state)) match {
              case Some(error) => throw FeedbackRun.Ended(of(Nil, ExecutionOutcome.Failed(error)))
              case None => throw SerializedException(failed(failure, runsAsWritten(state)), failure)
            }
          }
        }
        FeedbackRun(result, isolated.close)
  }

  /** The reason recorded for a run stopped at its time limit. */
  def timedOut(limit: FiniteDuration): String = s"The program did not finish within ${limit.toCoarsest} and was stopped."

  /** The reason recorded for a run that failed with `failure`: what failed underneath the execution clients that passed
    * it on ([[SerializedException.rootCauseOf]]), a Python error as far as it concerns the program ([[programError]]).
    */
  def failed(failure: Throwable, asWritten: Boolean): String =
    programError(failure, asWritten).getOrElse(message(failure))

  /** The program's error in `failure`, a Python traceback as far as it concerns the program
    * ([[PythonConsoleProgram.programError]]): the answer's result; none for a failure of the execution itself. Its frames
    * name lines of the code that ran, which are the student's only for a program that runs `asWritten`
    * ([[runsAsWritten]]); for the others the error stands alone.
    */
  def programError(failure: Throwable, asWritten: Boolean): Option[String] = programError(message(failure), asWritten)

  /** The program's error in `traceback` as [[programError]] reads it from a failure. */
  def programError(traceback: String, asWritten: Boolean): Option[String] =
    PythonConsoleProgram.programError(traceback, frames = asWritten).filter(_.nonEmpty)

  private def message(failure: Throwable): String = {
    val underlying = SerializedException.rootCauseOf(failure)
    Option(underlying.getMessage).filter(_.nonEmpty).getOrElse(underlying.getClass.getSimpleName)
  }

  /** Whether `state` runs as the text the student wrote: Python does; other languages run as the Python their
    * BeExpression prints ([[RunnableProgram.python]]).
    */
  def runsAsWritten(state: ProgrammingState): Boolean = ProgrammingState.readable(state) match {
    case text: ProgrammingStateTextBased => text.associatedLanguage == Python
    case _ => false
  }
}
