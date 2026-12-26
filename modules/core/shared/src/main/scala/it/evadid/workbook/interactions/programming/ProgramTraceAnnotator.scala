package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.distribution.command.{ExecutionProgress, ExecutionTimedOut}
import it.evadid.core.util.error.SerializedException
import it.evadid.vm.worker.WorkerCommands
import it.evadid.vm.worker.WorkerCommands.{RunProgramRequest, RunProgramResult}
import it.evadid.vm.execution.python.PythonConsoleProgram
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest, AnnotationRun, AnnotationState, AnnotationStatus, WorkbookInteractionAnnotator}
import it.evadid.vm.execution.{ExecutionOutcome, ProgramExecutionRecord, ProgramLogEvent, ProgramRunRecord, ProgramRunRequest, RunnableProgram}
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.PyodideTraceFormat
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}

import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.{DurationInt, FiniteDuration}
import java.time.Instant

/** Runs a program in Pyodide and annotates it with its record ([[PyodideTraceFormat]]): the program prepared from the
  * request's entry runs on a worker of its own with traced turtle calls ([[WorkerCommands.runProgram]]); its log arrives
  * as parts while it runs. Stopping terminates the worker, so an endless loop never blocks the worker feedback shares,
  * and the worker is released when the run ends; a run past the request's time limit is stopped and recorded as timed
  * out. A request that records steps ([[ProgramRunRequest.recordSteps]], the debugger's) also records each line with the
  * program's calls and their variables, up to its limit; only Python as written runs so, whose lines are the student's
  * ([[ProgramTraceAnnotator.runsAsWritten]]). By default a program also runs after each change of at least MINOR
  * importance (not while typing); runs of earlier answers continue and are recorded for them. At most
  * `maxConcurrentRuns` programs run at once; another one stops the oldest.
  */
final case class PyodideTraceAnnotator(override val runningBehavior: FeedbackRunningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR,
    override val maxConcurrentRuns: Int = 3) extends WorkbookInteractionAnnotator[ProgrammingState, ProgramRunRecord] {
  require(maxConcurrentRuns > 0, "At least one program must be able to run")
  val format: AnnotationFormat[ProgrammingState, ProgramRunRecord] = PyodideTraceFormat

  def annotate(state: ProgrammingState, request: AnnotationRequest, execution: ExecutionContextInformation,
      partial: ProgramRunRecord => Unit): AnnotationRun[ProgramRunRecord] = AnnotationRequest.programRun(state, request) match {
    case None => AnnotationRun(Future.failed(SerializedException("A Pyodide run needs a program run's request")), () => ())
    case Some(run) if run.recordSteps && !ProgramTraceAnnotator.runsAsWritten(state) =>
      AnnotationRun.ended(ProgramRunRecord.empty(run) match {
        case stepped: ProgramRunRecord.Stepped => stepped.copy(outcome = ExecutionOutcome.Unrunnable(ProgramTraceAnnotator.onlyPythonSteps))
        case other => other
      })
    case Some(run) => ProgramTraceAnnotator.runInPyodide(state, run, execution, partial)
  }
}

object ProgramTraceAnnotator {
  /** The runs a programming exercise offers ([[AnnotationFormat.programRuns]]): statically and in Pyodide, each also
    * after each change of at least MINOR importance; a run in Pyodide records steps when its request asks.
    */
  def all: List[WorkbookInteractionAnnotator[ProgrammingState, ?]] =
    List(ProgramRunAnnotator(runningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR), PyodideTraceAnnotator())

  private[programming] val onlyPythonSteps = "Only Python programs run line by line."

  /** Runs `state` as `run` asks in Pyodide ([[RunProgramRequest.python]]) on a worker of its own
    * ([[ExecutionContextInformation.isolatedExecution]]) within the request's time limit, which stopping terminates and
    * which is released before the result is known. The record holds the run's log after the notes on its start
    * ([[RunnableProgram.startNotes]]); parts go to `partial` as they arrive. A program that cannot start, raises an
    * error ([[failed]]), exceeds its limits or runs out of time ends the annotation with what it logged so far
    * ([[AnnotationRun.Ended]]), its log as the parts it sent; only a failure of the execution itself fails it.
    */
  private[programming] def runInPyodide(state: ProgrammingState, run: ProgramRunRequest, execution: ExecutionContextInformation,
      partial: ProgramRunRecord => Unit): AnnotationRun[ProgramRunRecord] =
    execution.isolatedExecution(run.limits.maxSeconds.seconds) match {
      case None => AnnotationRun(Future.failed(SerializedException("Programs run only where a worker of their own is available")), () => ())
      case Some(isolated) =>
        given ExecutionContext = execution.futureExecutionContext

        def of(log: Seq[ProgramLogEvent], outcome: ExecutionOutcome) = ProgramRunRecord.of(run, log, outcome)

        val notes = RunnableProgram.of(state, run.entry).startNotes(Instant.now())
        val running = ExecutionOutcome.Cancelled
        // The notes are the first part, so that each part holds only what arrived since the one before.
        if notes.nonEmpty then partial(of(notes, running))
        val ran = WorkerCommands.runProgram.sendCommandTo(isolated.client,
            RunProgramRequest(state, run),
            progress = ExecutionProgress.of[Seq[ProgramLogEvent]](entries => partial(of(entries, running)))).map(_.result).flatMap {
          case RunProgramResult.Unrunnable(reason) => Future.failed(AnnotationRun.Ended(of(Nil, ExecutionOutcome.Unrunnable(reason))))
          case RunProgramResult.Ran(log, ExecutionOutcome.Completed) => Future.successful(of(notes ++ log, ExecutionOutcome.Completed))
          case RunProgramResult.Ran(log, ExecutionOutcome.Failed(traceback)) =>
            Future.failed(AnnotationRun.Ended(of(Nil, ExecutionOutcome.Failed(programError(traceback, runsAsWritten(state)).getOrElse(traceback)))))
          case RunProgramResult.Ran(_, outcome) => Future.failed(AnnotationRun.Ended(of(Nil, outcome)))
        }
        val result = ran.transform { outcome =>
          // The worker is released before the result is known.
          isolated.close()
          outcome.recover {
            case ended: AnnotationRun.Ended[?] => throw ended
            case stopped: ExecutionTimedOut => throw AnnotationRun.Ended(of(Nil, ExecutionOutcome.TimedOut(timedOut(stopped.limit))))
            case failure => programError(failure, runsAsWritten(state)) match {
              case Some(error) => throw AnnotationRun.Ended(of(Nil, ExecutionOutcome.Failed(error)))
              case None => throw SerializedException(failed(failure, runsAsWritten(state)), failure)
            }
          }
        }
        AnnotationRun(result, isolated.close)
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

  /** `state`, a recorded run, as a console shows it: a run that completed its annotation but not the program (it failed,
    * could not start, timed out or exceeded its limits) shows as failed with the reason.
    */
  def shown[R <: ProgramExecutionRecord](state: AnnotationState[R]): AnnotationState[R] = state match {
    case AnnotationState.Generated(AnnotationStatus.Completed, value, at) =>
      AnnotationState.Generated(value.failure.fold(AnnotationStatus.Completed)(AnnotationStatus.Failed(_)), value, at)
    case other => other
  }

  /** Whether `state` runs as the text the student wrote: Python does; other languages run as the Python their
    * BeExpression prints ([[RunnableProgram.python]]).
    */
  def runsAsWritten(state: ProgrammingState): Boolean = ProgrammingState.readable(state) match {
    case text: ProgrammingStateTextBased => text.associatedLanguage == Python
    case _ => false
  }
}
