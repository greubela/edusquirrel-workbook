package it.evadid.workbook.interactions.programming

import it.evadid.distribution.command.{ExecutionTimedOut, SerializedException}
import it.evadid.distribution.commandTypes.WorkerCommands
import it.evadid.distribution.commandTypes.WorkerCommands.StaticRunRequest
import it.evadid.vm.simulation.{ProgramRun, ProgramRunConfig}
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest, AnnotationRun, AnnotationState, AnnotationStatus, WorkbookInteractionAnnotator}
import it.evadid.vm.simulation.python.ProgramTrace
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramRunFormat
import it.evadid.workbook.abstractions.grading.GradingEvidence
import it.evadid.workbook.interactions.programming.state.ProgrammingState

import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.{Duration, FiniteDuration}

/** Runs a program statically on the shared interpreter as a request configures it ([[ProgramRunFormat.runOf]],
  * [[ProgramRun.of]]) and annotates it with the run ([[ProgramRunFormat]]), one annotation per configuration: Eva's
  * static Run, which a programming exercise runs after each change ([[ProgramTraceAnnotator.all]]), and the runs graders
  * judge ([[ProgramRunAnnotator.read]]), which they request only. A run goes to a worker of its own where there is one
  * (stopping it terminates the worker; a run taking longer than `timeout` fails with a reason saying so), else it runs
  * here. A program that cannot run, fails or exceeds the interpreter's limits completes the annotation with the reason,
  * as that is the answer's result.
  */
final case class ProgramRunAnnotator(timeout: FiniteDuration = ProgramTraceAnnotator.defaultTimeout,
    override val runningBehavior: FeedbackRunningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY)
  extends WorkbookInteractionAnnotator[ProgrammingState, ProgramRun] {
  require(timeout > Duration.Zero, "A program needs time to run")
  val format: AnnotationFormat[ProgrammingState, ProgramRun] = ProgramRunFormat

  def annotate(state: ProgrammingState, request: AnnotationRequest, execution: ExecutionContextInformation,
      partial: ProgramRun => Unit): AnnotationRun[ProgramRun] = ProgramRunFormat.runOf(state, request) match {
    case None => AnnotationRun(Future.failed(SerializedException("A static program run needs its configuration")), () => ())
    case Some(run) =>
      given ExecutionContext = execution.futureExecutionContext

      execution.isolatedExecution(timeout) match {
        case Some(isolated) =>
          val result = WorkerCommands.staticRun.sendCommandTo(isolated.client, StaticRunRequest(state, run)).map(_.result).transform { outcome =>
            // The worker is released before the result is known.
            isolated.close()
            outcome.recover {
              case timedOut: ExecutionTimedOut => throw SerializedException(ProgramTraceAnnotator.timedOut(timedOut.limit))
            }
          }
          AnnotationRun(result, isolated.close)
        case None =>
          val cancelled = AtomicBoolean(false)
          AnnotationRun(Future(ProgramRun.of(state, run, () => cancelled.get())), () => cancelled.set(true))
      }
  }
}

object ProgramRunAnnotator {
  /** How Eva's console shows `run`, a static run of `state` (Run): as the trace of its log, led by the notes on where it
    * started ([[ProgramTraceAnnotator.startNotes]]); a run that did not complete shows as failed with the reason.
    */
  def console(state: ProgrammingState, run: AnnotationState[ProgramRun]): AnnotationState[ProgramTrace] = {
    def trace(value: ProgramRun, at: Instant) = {
      val main = value.run.main.orElse(ProgramTraceAnnotator.startMain(state))
      ProgramTrace.of(ProgramTraceAnnotator.startNotes(state, main) ++ value.log(at), main)
    }

    run match {
      case AnnotationState.Requested(since) => AnnotationState.Requested(since)
      case AnnotationState.Running(partial, since) => AnnotationState.Running(trace(partial, since), since)
      case AnnotationState.Generated(status, value, at) => AnnotationState.Generated(
        value.failure.filter(_ => status == AnnotationStatus.Completed).fold(status)(AnnotationStatus.Failed(_)), trace(value, at), at)
    }
  }

  /** The run `run` of the graded answer, as a grader reads it from `evidence`: the recorded one, else a new one. */
  def read(evidence: GradingEvidence[ProgrammingState], run: ProgramRunConfig): Future[ProgramRun] =
    evidence.annotations.fold(Future.failed[ProgramRun](SerializedException("The program run cannot be read here"))) {
      _.annotation(ProgramRunFormat, AnnotationRequest.RunProgram(run), force = true)
    }
}
