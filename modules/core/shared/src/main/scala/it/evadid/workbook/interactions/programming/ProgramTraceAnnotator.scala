package it.evadid.workbook.interactions.programming

import it.evadid.distribution.command.{ExecutionProgress, ExecutionTimedOut, SerializedException}
import it.evadid.distribution.commandTypes.WorkerCommands
import it.evadid.distribution.commandTypes.WorkerCommands.{ProgramAnalysisRequest, RunPythonRequest}
import it.evadid.vm.conversion.{MainEntry, ProgrammingStateConverter}
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.simulation.python.{ProgramLogEvent, ProgramLogKind, ProgramTrace, PythonTurtleCalls}
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest, AnnotationRun, WorkbookInteractionAnnotator}
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramTraceFormat
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateInternalRepresentation}

import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.{Duration, DurationInt, FiniteDuration}

/** Runs a program dynamically and annotates it with its console log ([[ProgramTraceFormat]]): it converts the
  * program to Python through the shared BeExpression and runs it in Pyodide with traced turtle calls, on a worker of
  * its own that stopping terminates, so an endless loop never blocks the worker feedback shares. The log's entries
  * arrive as parts while the program runs. Each request to the worker (converting, then loading Pyodide and running)
  * may take `timeout`; a run that takes longer is stopped and fails with a reason saying so. By default a program also
  * runs after each change of at least MINOR importance (not while typing); runs of earlier answers continue and are
  * recorded for them. At most `maxConcurrentRuns` programs run at once; another one stops the oldest.
  *
  * A run starts at the main method the request names ([[AnnotationRequest.RunMain]]), else at the program's first one
  * ([[mainToRun]]); the trace records which one ran.
  */
final case class ProgramTraceAnnotator(environment: ProgrammingEnvironment, timeout: FiniteDuration = ProgramTraceAnnotator.defaultTimeout,
    override val runningBehavior: FeedbackRunningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR,
    override val maxConcurrentRuns: Int = 3)
    extends WorkbookInteractionAnnotator[ProgrammingState, ProgramTrace] {
  require(maxConcurrentRuns > 0, "At least one program must be able to run")
  require(timeout > Duration.Zero, "A program needs time to run")
  val format: AnnotationFormat[ProgrammingState, ProgramTrace] = ProgramTraceFormat

  def annotate(state: ProgrammingState, request: AnnotationRequest, execution: ExecutionContextInformation,
      partial: ProgramTrace => Unit): AnnotationRun[ProgramTrace] =
    (ProgramTraceAnnotator.mainToRun(state, request), execution.isolatedExecution(timeout)) match {
      case (_, None) => AnnotationRun(Future.failed(SerializedException("Programs run only where a worker of their own is available")), () => ())
      case (Left(reason), Some(isolated)) =>
        isolated.close()
        AnnotationRun(Future.failed(SerializedException(reason)), () => ())
      case (Right(main), Some(isolated)) =>
        given ExecutionContext = execution.futureExecutionContext
        val notes = ProgramTraceAnnotator.startNotes(state, main)
        val result = WorkerCommands.programAnalysis.sendCommandTo(isolated.client, ProgramAnalysisRequest(state, environment, main))
          .map(_.result.python).flatMap {
            case Left(reason) => Future.failed(SerializedException(reason))
            case Right(python) => WorkerCommands.runPython.sendCommandTo(isolated.client, RunPythonRequest(python, turtleCalls = PythonTurtleCalls.Traced),
              progress = ExecutionProgress.of[Seq[ProgramLogEvent]](entries => partial(ProgramTrace.of(notes ++ entries, main))))
              .map(reply => ProgramTrace.of(notes ++ reply.result.log, main))
          }.transform { outcome =>
            // The worker is released before the result is known.
            isolated.close()
            outcome.recover { case timedOut: ExecutionTimedOut => throw SerializedException(ProgramTraceAnnotator.timedOut(timedOut.limit)) }
          }
        AnnotationRun(result, isolated.close)
    }
}

object ProgramTraceAnnotator {
  val defaultTimeout: FiniteDuration = 2.minutes

  /** The main methods of a Java or Python program ([[ProgrammingStateConverter.mainEntries]]); none for other programs
    * and for text that does not parse.
    */
  private def mainsOf(state: ProgrammingState): Vector[MainEntry] = state match {
    case value: ProgrammingStateInternalRepresentation => ProgrammingStateConverter.mainEntries(value.raw).toOption.getOrElse(Vector.empty)
    case _ => Vector.empty
  }

  /** The main method a run for `request` starts at: the requested one, else the program's first one; none for a program
    * without main methods, which runs from its start. A requested main method the program does not have is the reason
    * the run fails.
    */
  def mainToRun(state: ProgrammingState, request: AnnotationRequest): Either[String, Option[StructurePath]] = request match {
    case AnnotationRequest.OfAnswer => Right(mainsOf(state).headOption.map(_.path))
    case AnnotationRequest.RunMain(main) => Either.cond(mainsOf(state).exists(_.path == main), Some(main),
      s"The program has no main method ${main.label}.")
  }

  /** A warning before the output of a program with several main methods (Java classes holding a `main`): only `main`
    * ran.
    */
  def startNotes(state: ProgrammingState, main: Option[StructurePath]): Seq[ProgramLogEvent] = (mainsOf(state), main) match {
    case (mains, Some(ran)) if mains.size > 1 => Seq(ProgramLogEvent(java.time.Instant.now(), ProgramLogKind.Warning,
      s"Several main methods were found (in ${mains.map(_.owner.label).mkString(", ")}); only ${StructurePath(ran.definitions.dropRight(1)).label}.main was run.\n"))
    case _ => Nil
  }

  /** The reason recorded for a run stopped at its time limit. */
  def timedOut(limit: FiniteDuration): String = s"The program did not finish within ${limit.toCoarsest} and was stopped."
}
