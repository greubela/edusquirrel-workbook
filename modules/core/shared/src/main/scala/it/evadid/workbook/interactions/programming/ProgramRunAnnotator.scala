package it.evadid.workbook.interactions.programming

import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.core.util.error.SerializedException
import it.evadid.vm.execution.{ExecutionOutcome, ProgramEntry, ProgramRun, ProgramRunRequest}
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest, AnnotationRun, AnnotationState, AnnotationStatus, WorkbookInteractionAnnotator}
import it.evadid.vm.execution.python.ProgramTrace
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramRunFormat
import it.evadid.workbook.abstractions.grading.GradingEvidence
import it.evadid.vm.state.ProgrammingState

import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import scala.concurrent.Future

/** Runs a program statically on the shared interpreter as a request configures it ([[ProgramRunFormat.runOf]],
  * [[ProgramRun.of]]) and annotates it with the run ([[ProgramRunFormat]]), one annotation per configuration: Eva's
  * static Run, which a programming exercise runs after each change ([[ProgramTraceAnnotator.all]]), and the runs graders
  * judge ([[ProgramRunAnnotator.read]]), which they request only. A run executes here, without a worker: the
  * interpreter's limits ([[it.evadid.vm.execution.ProgramRunRequest.limits]]) end every run, and stopping one ends it at
  * its next step. A program that cannot run, fails or exceeds those limits completes the annotation with the reason, as
  * that is the answer's result.
  */
final case class ProgramRunAnnotator(override val runningBehavior: FeedbackRunningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY)
  extends WorkbookInteractionAnnotator[ProgrammingState, ProgramRun] {
  val format: AnnotationFormat[ProgrammingState, ProgramRun] = ProgramRunFormat

  def annotate(state: ProgrammingState, request: AnnotationRequest, execution: ExecutionContextInformation,
      partial: ProgramRun => Unit): AnnotationRun[ProgramRun] = ProgramRunFormat.runOf(state, request) match {
    case None => AnnotationRun(Future.failed(SerializedException("A static program run needs its request")), () => ())
    case Some(run) =>
      val cancelled = AtomicBoolean(false)
      AnnotationRun(Future(ProgramRun.of(state, run, () => cancelled.get()))(using execution.futureExecutionContext), () => cancelled.set(true))
  }
}

object ProgramRunAnnotator {
  /** How Eva's console shows `run`, a static run of `state` (Run): as the trace of its log, led by the notes on where it
    * started ([[ProgramTraceAnnotator.startNotes]]); a run that did not complete shows as failed with the reason
    * ([[ProgramTraceAnnotator.shown]]).
    */
  def console(state: ProgrammingState, run: AnnotationState[ProgramRun]): AnnotationState[ProgramTrace] = {
    def trace(value: ProgramRun, at: Instant) = {
      // The static run's own words for why it did not complete.
      val outcome = value.failure.fold(ExecutionOutcome.Completed)(ExecutionOutcome.Failed(_))
      value.entry match {
        case ProgramEntry.Startup(chosen) =>
          val main = chosen.orElse(ProgramAnalysis.startMain(state))
          ProgramTrace.of(ProgramTraceAnnotator.startNotes(state, main) ++ value.log(at), ProgramEntry.Startup(main), outcome)
        case call: ProgramEntry.Call => ProgramTrace.of(value.log(at), call, outcome)
      }
    }

    ProgramTraceAnnotator.shown(run match {
      case AnnotationState.Requested(since) => AnnotationState.Requested(since)
      case AnnotationState.Running(partial, since) => AnnotationState.Running(trace(partial, since), since)
      case AnnotationState.Generated(status, value, at) => AnnotationState.Generated(status, trace(value, at), at)
    })
  }

  /** The run `run` of the graded answer, as a grader reads it from `evidence`: the recorded one, else a new one. */
  def read(evidence: GradingEvidence[ProgrammingState], run: ProgramRunRequest): Future[ProgramRun] =
    evidence.annotations.fold(Future.failed[ProgramRun](SerializedException("The program run cannot be read here"))) {
      _.annotation(ProgramRunFormat, AnnotationRequest.Run(run), force = true)
    }
}
