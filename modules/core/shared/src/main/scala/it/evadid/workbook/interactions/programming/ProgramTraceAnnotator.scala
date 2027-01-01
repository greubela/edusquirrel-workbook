package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.conversion.layer.Messages
import it.evadid.distribution.command.{ExecutionProgress, ExecutionTimedOut}
import it.evadid.core.util.error.{FailureCause, SerializedException}
import it.evadid.vm.worker.WorkerCommands
import it.evadid.vm.worker.WorkerCommands.{RunProgramRequest, RunProgramResult}
import it.evadid.vm.execution.python.PythonConsoleProgram
import it.evadid.workbook.abstractions.{ExecutionContextInformation, ExecutionWorker, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.annotation.WorkbookInteractionAnnotator
import it.evadid.workbook.abstractions.feedback.FeedbackRun
import it.evadid.vm.execution.{ExecutionOutcome, ProgramEngine, ProgramEntry, ProgramLogEntry, ProgramLogEvent, ProgramRecording, ProgramRunRecord, ProgramRunRequest, RunnableProgram}
import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.vm.modules.BeModules
import it.evadid.vm.state.ProgrammingState

import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.FiniteDuration
import java.time.Instant

object ProgramTraceAnnotator {
  /** The runs a programming exercise offers ([[ProgramRunAnnotator]]): by any engine, the learner's own run also after
    * each change of at least MINOR importance; a run in Pyodide records states when its request asks.
    */
  def all: List[WorkbookInteractionAnnotator[ProgrammingState, ?]] =
    List(ProgramRunAnnotator(runningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR))

  private[programming] val onlyPythonSteps = Messages("RunOnlyPythonSteps")
  private[programming] val noObservations = Messages("RunNoObservations")
  private[programming] val noCalls = Messages("RunNoCalls")
  private[programming] val noTurtleQueries = Messages("RunNoTurtleQueries")

  /** Why Pyodide cannot run `run` of `state`, none where it can: states only of Python as written, whose lines are the
    * student's ([[RunnableProgram.runsAsWritten]]); no observations ([[ProgramRunRequest.observe]]); no call of a single function;
    * no program that asks the turtle where it is ([[TurtleOperations.queryOf]]), as the recording stubs draw nothing and
    * hold no position; no program without the inputs it needs ([[it.evadid.vm.execution.ModuleInputs.missing]]), which the static run
    * refuses as well.
    */
  def unsupported(state: ProgrammingState, run: ProgramRunRequest): Option[MessageText] =
    if run.recording != ProgramRecording.Log && !RunnableProgram.runsAsWritten(state) then Some(onlyPythonSteps)
    else if run.observe then Some(noObservations)
    else run.entry match {
      case _: ProgramEntry.Call => Some(noCalls)
      case _ => RunnableProgram.of(state, run.entry).expression.toOption.flatMap { program =>
        Option.when(program.expression.moduleCalls(BeModules.Turtle).exists(call => TurtleOperations.queryOf(call.funcDef).nonEmpty))(noTurtleQueries)
          .orElse(run.inputs.missing(program.expression).map(MessageText.Untranslated(_)))
      }
    }

  /** A Pyodide run where no worker of its own is available, a failure of the execution itself. */
  private[programming] def noWorker: FeedbackRun[ProgramRunRecord] = FeedbackRun(Future.failed(SerializedException.failed(FailureCause.Unavailable,
    "Programs run only where a worker of their own is available")), () => ())

  /** Runs `state` as `run` asks in Pyodide ([[RunProgramRequest.python]]) on `worker` ([[ExecutionWorker]], a worker of its own or the
    * shared one, [[it.evadid.vm.execution.ProgramStop]]) within the request's time limit; stopping releases the worker, and it is released before the result is known. The record holds the run's log after the notes on its start
    * ([[RunnableProgram.startNotes]]); parts go to `partial` as they arrive. A program that cannot start, raises an
    * error ([[failed]]), exceeds its limits or runs out of time ends the annotation with what it logged so far
    * ([[FeedbackRun.Ended]]), its log as the parts it sent; only a failure of the execution itself fails it.
    */
  private[programming] def runInPyodide(state: ProgrammingState, run: ProgramRunRequest, execution: ExecutionContextInformation,
      worker: ExecutionWorker, partial: ProgramRunRecord => Unit): FeedbackRun[ProgramRunRecord] = {
    given ExecutionContext = execution.futureExecutionContext

    val asWritten = RunnableProgram.runsAsWritten(state)
    val written = RunnableProgram.writtenFiles(state)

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
    val ran = WorkerCommands.runProgram.sendCommandTo(worker.client,
      RunProgramRequest(state, run),
      progress = ExecutionProgress.of[Seq[ProgramLogEvent]](entries => partial(of(entries, running)))).map(_.result).flatMap {
      case RunProgramResult.Unrunnable(reason) => Future.failed(FeedbackRun.Ended(of(Nil, ExecutionOutcome.Unrunnable(MessageText.Untranslated(reason)))))
      case RunProgramResult.Ran(log, ExecutionOutcome.Completed) => Future.successful(of(notes ++ log, ExecutionOutcome.Completed))
      case RunProgramResult.Ran(log, ExecutionOutcome.Failed(traceback)) =>
        Future.failed(FeedbackRun.Ended(of(Nil, ExecutionOutcome.Failed(programError(traceback, written).getOrElse(traceback)))))
      case RunProgramResult.Ran(_, outcome) => Future.failed(FeedbackRun.Ended(of(Nil, outcome)))
    }
    val result = ran.transform { outcome =>
      // The worker is released before the result is known.
      worker.release()
      outcome.recover {
        case ended: FeedbackRun.Ended[?] => throw ended
        case stopped: ExecutionTimedOut => throw FeedbackRun.Ended(of(Nil, ExecutionOutcome.TimedOut(timedOut(stopped.limit))))
        case failure => programError(failure, written) match {
          case Some(error) => throw FeedbackRun.Ended(of(Nil, ExecutionOutcome.Failed(error)))
          case None => throw SerializedException(failed(failure, written), failure)
        }
      }
    }
    FeedbackRun(result, worker.release)
  }

  /** The reason recorded for a run stopped at its time limit, in whole seconds, rounded up. */
  def timedOut(limit: FiniteDuration): MessageText = Messages("RunTimedOut", Messages.number(((limit.toMillis + 999) / 1000).toInt))

  /** The reason recorded for a run that failed with `failure`: what failed underneath the execution clients that passed
    * it on ([[SerializedException.rootCauseOf]]), a Python error as far as it concerns the program ([[programError]]).
    */
  def failed(failure: Throwable, written: Set[String]): String =
    programError(failure, written).getOrElse(message(failure))

  /** The program's error in `failure`, a Python traceback as far as it concerns the program
    * ([[PythonConsoleProgram.programError]]): the answer's result; none for a failure of the execution itself. Its frames
    * name lines of the code that ran, which are the student's only in the `written` files of a program that runs as
    * written ([[RunnableProgram.writtenFiles]]); for the others the error stands alone.
    */
  def programError(failure: Throwable, written: Set[String]): Option[String] = programError(message(failure), written)

  /** The program's error in `traceback` as [[programError]] reads it from a failure. */
  def programError(traceback: String, written: Set[String]): Option[String] =
    PythonConsoleProgram.programError(traceback, written).filter(_.nonEmpty)

  private def message(failure: Throwable): String = {
    val underlying = SerializedException.rootCauseOf(failure)
    Option(underlying.getMessage).filter(_.nonEmpty).getOrElse(underlying.getClass.getSimpleName)
  }
}
