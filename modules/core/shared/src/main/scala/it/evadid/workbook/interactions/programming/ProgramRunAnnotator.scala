package it.evadid.workbook.interactions.programming

import it.evadid.core.util.error.SerializedException
import it.evadid.vm.execution.{ProgramRun, ProgramRunRecord, ProgramRunRequest}
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest, WorkbookInteractionAnnotator}
import it.evadid.workbook.abstractions.feedback.FeedbackRun
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramRunFormat
import it.evadid.workbook.abstractions.grading.GradingEvidence
import it.evadid.vm.state.ProgrammingState

import java.util.concurrent.atomic.AtomicBoolean
import scala.concurrent.Future

/** Runs a program statically on the shared interpreter as a request configures it ([[AnnotationRequest.programRun]],
  * [[ProgramRun.of]]) and annotates it with the run ([[ProgramRunFormat]]), one annotation per request: Eva's
  * static Run, which a programming exercise runs after each change ([[ProgramTraceAnnotator.all]]), and the runs graders
  * judge ([[ProgramRunAnnotator.read]]), which they request only. A run executes here, without a worker: the
  * interpreter's limits ([[it.evadid.vm.execution.ProgramRunRequest.limits]]) end every run, and stopping one ends it at
  * its next step. A program that cannot run, fails or exceeds those limits completes the annotation with the reason, as
  * that is the answer's result. The startup run with default limits is the analysis's
  * ([[ExecutionContextInformation.analysis]]), so the program runs from its start once for the analysis and this annotation.
  */
final case class ProgramRunAnnotator(override val runningBehavior: FeedbackRunningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY)
  extends WorkbookInteractionAnnotator[ProgrammingState, ProgramRunRecord] {
  val format: AnnotationFormat[ProgrammingState, ProgramRunRecord] = ProgramRunFormat

  def annotate(state: ProgrammingState, request: AnnotationRequest, execution: ExecutionContextInformation,
      partial: ProgramRunRecord => Unit): FeedbackRun[ProgramRunRecord] = AnnotationRequest.programRun(state, request) match {
    case None => FeedbackRun(Future.failed(SerializedException("A static program run needs its request")), () => ())
    // The startup run is the one the analysis holds, so it runs once.
    case Some(run) if run == ProgramRunRequest().resolved(state) => FeedbackRun(execution.analysis(state).map(_.run)(using execution.futureExecutionContext), () => ())
    case Some(run) =>
      val cancelled = AtomicBoolean(false)
      FeedbackRun(Future(ProgramRun.of(state, run, () => cancelled.get()))(using execution.futureExecutionContext), () => cancelled.set(true))
  }
}

object ProgramRunAnnotator {
  /** The run `run` of the graded answer, as a grader reads it from `evidence`: the recorded one, else a new one. */
  def read(evidence: GradingEvidence[ProgrammingState], run: ProgramRunRequest): Future[ProgramRunRecord] =
    evidence.annotations.fold(Future.failed[ProgramRunRecord](SerializedException("The program run cannot be read here"))) {
      _.annotation(ProgramRunFormat, AnnotationRequest.Run(run), force = true)
    }
}
