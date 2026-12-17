package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.distribution.command.{ExecutionProgress, ExecutionTimedOut, SerializedException}
import it.evadid.distribution.commandTypes.WorkerCommands
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.distribution.commandTypes.WorkerCommands.{ProgramAnalysisRequest, RunPythonRequest}
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.simulation.python.{ProgramLogEvent, ProgramLogKind, ProgramTrace, PythonConsoleProgram, PythonTurtleCalls}
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest, AnnotationRun, WorkbookInteractionAnnotator}
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.PyodideTraceFormat
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateTextBased}

import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.{Duration, DurationInt, FiniteDuration}
import java.time.Instant

/** Runs a program dynamically and annotates it with its console log ([[PyodideTraceFormat]]): it converts the program to
  * Python through the shared BeExpression and runs it in Pyodide with traced turtle calls; the log's entries arrive as
  * parts while the program runs. Each run goes to a worker of its own that stopping terminates, so an endless loop never
  * blocks the worker feedback shares, and the worker is released when the run ends. Each request to the worker may take
  * `timeout`; a run that takes longer is stopped and fails with a reason saying so. Any failure records the program's
  * error alone ([[ProgramTraceAnnotator.failed]]). By default a program also runs after each change of at least MINOR
  * importance (not while typing); runs of earlier answers continue and are recorded for them. At most
  * `maxConcurrentRuns` programs run at once; another one stops the oldest.
  *
  * A run starts at the main method the request names ([[AnnotationRequest.RunMain]]), else at the program's first one
  * ([[ProgramTraceAnnotator.mainToRun]]); the trace records which one ran.
  */
final case class PyodideTraceAnnotator(timeout: FiniteDuration = ProgramTraceAnnotator.defaultTimeout,
    override val runningBehavior: FeedbackRunningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR,
    override val maxConcurrentRuns: Int = 3) extends WorkbookInteractionAnnotator[ProgrammingState, ProgramTrace] {
  require(maxConcurrentRuns > 0, "At least one program must be able to run")
  require(timeout > Duration.Zero, "A program needs time to run")
  val format: AnnotationFormat[ProgrammingState, ProgramTrace] = PyodideTraceFormat

  def annotate(state: ProgrammingState, request: AnnotationRequest, execution: ExecutionContextInformation,
      partial: ProgramTrace => Unit): AnnotationRun[ProgramTrace] =
    (ProgramTraceAnnotator.mainToRun(state, request), execution.isolatedExecution(timeout)) match {
      case (_, None) => AnnotationRun(Future.failed(SerializedException("Programs run only where a worker of their own is available")), () => ())
      case (Left(reason), Some(isolated)) =>
        isolated.close()
        AnnotationRun(Future.failed(SerializedException(reason)), () => ())
      case (Right(main), Some(isolated)) =>
        given ExecutionContext = execution.futureExecutionContext

        val result = trace(isolated.client, state, main, ProgramTraceAnnotator.startNotes(state, main), partial).transform { outcome =>
          // The worker is released before the result is known.
          isolated.close()
          outcome.recover {
            case timedOut: ExecutionTimedOut => throw SerializedException(ProgramTraceAnnotator.timedOut(timedOut.limit))
            case failure => throw SerializedException(ProgramTraceAnnotator.failed(failure, ProgramTraceAnnotator.runsAsWritten(state)), failure)
          }
        }
        AnnotationRun(result, isolated.close)
    }

  /** Runs `state` from `main` on `client`, a worker of its own; `notes` lead its log, and parts go to `partial`. */
  private def trace(client: ExecutionClient, state: ProgrammingState, main: Option[StructurePath], notes: Seq[ProgramLogEvent],
      partial: ProgramTrace => Unit)(using ExecutionContext): Future[ProgramTrace] =
    WorkerCommands.programAnalysis.sendCommandTo(client, ProgramAnalysisRequest(state, main)).map(_.result.python).flatMap {
      case Left(reason) => Future.failed(SerializedException(reason))
      case Right(python) => WorkerCommands.runPython.sendCommandTo(client, RunPythonRequest(python, turtleCalls = PythonTurtleCalls.Traced),
          progress = ExecutionProgress.of[Seq[ProgramLogEvent]](entries => partial(ProgramTrace.of(notes ++ entries, main))))
        .map(reply => ProgramTrace.of(notes ++ reply.result.log, main))
    }
}

object ProgramTraceAnnotator {
  val defaultTimeout: FiniteDuration = 2.minutes

  /** The runs a programming exercise offers ([[AnnotationFormat.programRuns]]): statically and in Pyodide, each also
    * after each change of at least MINOR importance.
    */
  def all: List[WorkbookInteractionAnnotator[ProgrammingState, ?]] =
    List(ProgramRunAnnotator(runningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR), PyodideTraceAnnotator())

  /** The main method a run for `request` starts at: the requested one, else the program's start ([[startMain]]). A
    * requested main method the program does not have is the reason the run fails.
    */
  def mainToRun(state: ProgrammingState, request: AnnotationRequest): Either[String, Option[StructurePath]] = request match {
    case AnnotationRequest.OfAnswer => Right(startMain(state))
    case AnnotationRequest.RunMain(main) => Either.cond(ProgramAnalysis.mainsOf(state).exists(_.path == main), Some(main),
      s"The program has no main method ${main.label}.")
    case AnnotationRequest.RunTest(_) => Left("A program run starts at a main method, not at a test.")
    case AnnotationRequest.RunProgram(_) => Left("A traced run starts at a main method, not at a configured static run.")
    case AnnotationRequest.SimulateFlow(_) => Left("A program is run, not simulated as an evacuation.")
  }

  /** Where a plain Run of `state` starts: its first main method ([[ProgramAnalysis.mainsOf]]); none for a program
    * without main methods (Python module code, Snap, block programs), which runs from its start.
    */
  def startMain(state: ProgrammingState): Option[StructurePath] = ProgramAnalysis.mainsOf(state).headOption.map(_.path)

  /** A warning before the output of a program with several main methods (Java classes holding a `main`): only `main`
    * ran.
    */
  def startNotes(state: ProgrammingState, main: Option[StructurePath]): Seq[ProgramLogEvent] = (ProgramAnalysis.mainsOf(state), main) match {
    case (mains, Some(ran)) if mains.size > 1 => Seq(ProgramLogEvent(Instant.now(), ProgramLogKind.Warning,
      s"Several main methods were found (in ${mains.map(_.owner.label).mkString(", ")}); only ${StructurePath(ran.definitions.dropRight(1)).label}.main was run.\n"))
    case _ => Nil
  }

  /** The reason recorded for a run stopped at its time limit. */
  def timedOut(limit: FiniteDuration): String = s"The program did not finish within ${limit.toCoarsest} and was stopped."

  /** The reason recorded for a run that failed with `failure`: what failed underneath the execution clients that passed
    * it on ([[SerializedException.rootCauseOf]]), a Python error as far as it concerns the program
    * ([[PythonConsoleProgram.programError]]). Its frames name lines of the code that ran, which are the student's only
    * for a program that runs `asWritten` ([[runsAsWritten]]); for the others the error stands alone.
    */
  def failed(failure: Throwable, asWritten: Boolean): String = {
    val underlying = SerializedException.rootCauseOf(failure)
    val message = Option(underlying.getMessage).filter(_.nonEmpty).getOrElse(underlying.getClass.getSimpleName)
    PythonConsoleProgram.programError(message, frames = asWritten).filter(_.nonEmpty).getOrElse(message)
  }

  /** Whether `state` runs as the text the student wrote: Python does; other languages run as the Python their
    * BeExpression prints ([[ProgramAnalysis.python]]).
    */
  def runsAsWritten(state: ProgrammingState): Boolean = ProgrammingState.readable(state) match {
    case text: ProgrammingStateTextBased => text.associatedLanguage == Python
    case _ => false
  }
}
