package it.evadid.workbook.interactions.programming

import it.evadid.distribution.command.{ExecutionProgress, ExecutionTimedOut, SerializedException}
import it.evadid.distribution.commandTypes.WorkerCommands
import it.evadid.distribution.commandTypes.WorkerCommands.{ProgramAnalysisRequest, RunPythonRequest}
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.simulation.python.{ProgramLogEvent, ProgramLogKind, ProgramTrace, PythonTurtleCalls}
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRun, WorkbookInteractionAnnotator}
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramTraceFormat
import it.evadid.workbook.interactions.programming.state.ProgrammingState

import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.{Duration, DurationInt, FiniteDuration}

/** Runs a program dynamically and annotates it with its console log ([[ProgramTraceFormat]]): it converts the
  * program to Python through the shared BeExpression and runs it in Pyodide with traced turtle calls, on a worker of
  * its own that stopping terminates, so an endless loop never blocks the worker feedback shares. The log's entries
  * arrive as parts while the program runs. Each request to the worker (converting, then loading Pyodide and running)
  * may take `timeout`; a run that takes longer is stopped and fails with a reason saying so. By default a program also
  * runs after each change of at least MINOR importance (not while typing); runs of earlier answers continue and are
  * recorded for them. At most `maxConcurrentRuns` programs run at once; another one stops the oldest.
  */
final case class ProgramTraceAnnotator(environment: ProgrammingEnvironment, timeout: FiniteDuration = ProgramTraceAnnotator.defaultTimeout,
    override val runningBehavior: FeedbackRunningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR,
    override val maxConcurrentRuns: Int = 3)
    extends WorkbookInteractionAnnotator[ProgrammingState, ProgramTrace] {
  require(maxConcurrentRuns > 0, "At least one program must be able to run")
  require(timeout > Duration.Zero, "A program needs time to run")
  val format: AnnotationFormat[ProgrammingState, ProgramTrace] = ProgramTraceFormat

  def annotate(state: ProgrammingState, execution: ExecutionContextInformation, partial: ProgramTrace => Unit): AnnotationRun[ProgramTrace] =
    execution.isolatedExecution(timeout) match {
      case None => AnnotationRun(Future.failed(SerializedException("Programs run only where a worker of their own is available")), () => ())
      case Some(isolated) =>
        given ExecutionContext = execution.futureExecutionContext
        val notes = ProgramTraceAnnotator.startNotes(state)
        val result = WorkerCommands.programAnalysis.sendCommandTo(isolated.client, ProgramAnalysisRequest(state, environment))
          .map(_.result.python).flatMap {
            case Left(reason) => Future.failed(SerializedException(reason))
            case Right(python) => WorkerCommands.runPython.sendCommandTo(isolated.client, RunPythonRequest(python, turtleCalls = PythonTurtleCalls.Traced),
              progress = ExecutionProgress.of[Seq[ProgramLogEvent]](entries => partial(ProgramTrace.of(notes ++ entries))))
              .map(reply => ProgramTrace.of(notes ++ reply.result.log))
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

  /** A warning before the output of a Java program with several classes holding a `main`: only the first one runs. */
  def startNotes(state: ProgrammingState): Seq[ProgramLogEvent] = state match {
    case javaState: it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation
        if javaState.associatedLanguage == it.evadid.core.datastructures.language.AppLanguage.Java =>
      it.evadid.vm.conversion.ProgrammingStateConverter.source(javaState.text, it.evadid.core.datastructures.language.AppLanguage.Java).entryClasses match {
        case first +: others if others.nonEmpty => Seq(ProgramLogEvent(java.time.Instant.now(), ProgramLogKind.Warning,
          s"Several main methods were found (in ${(first +: others).mkString(", ")}); only $first.main was run.\n"))
        case _ => Nil
      }
    case _ => Nil
  }

  /** The reason recorded for a run stopped at its time limit. */
  def timedOut(limit: FiniteDuration): String = s"The program did not finish within ${limit.toCoarsest} and was stopped."
}
