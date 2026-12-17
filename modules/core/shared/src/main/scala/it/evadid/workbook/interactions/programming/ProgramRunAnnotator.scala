package it.evadid.workbook.interactions.programming

import it.evadid.distribution.command.SerializedException
import it.evadid.vm.simulation.{ProgramRun, ProgramRunConfig}
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest, AnnotationRun, WorkbookInteractionAnnotator}
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramRunFormat
import it.evadid.workbook.abstractions.grading.GradingEvidence
import it.evadid.workbook.interactions.programming.state.ProgrammingState

import java.util.concurrent.atomic.AtomicBoolean
import scala.concurrent.Future

/** Runs a program statically as a request configures it ([[ProgramRun.of]]) and annotates it with the run
  * ([[ProgramRunFormat]]), one annotation per configuration, which runs only when a grader judging that run asks for it
  * ([[ProgramRunAnnotator.read]]). A program that cannot run completes the annotation with the reason, as that is the
  * answer's result.
  */
final case class ProgramRunAnnotator() extends WorkbookInteractionAnnotator[ProgrammingState, ProgramRun] {
  val format: AnnotationFormat[ProgrammingState, ProgramRun] = ProgramRunFormat

  def annotate(state: ProgrammingState, request: AnnotationRequest, execution: ExecutionContextInformation,
      partial: ProgramRun => Unit): AnnotationRun[ProgramRun] = request match {
    case AnnotationRequest.RunProgram(run) =>
      val cancelled = AtomicBoolean(false)
      AnnotationRun(Future(ProgramRun.of(state, run, () => cancelled.get()))(using execution.futureExecutionContext),
        () => cancelled.set(true))
    case _ => AnnotationRun(Future.failed(SerializedException("A static program run needs its configuration")), () => ())
  }
}

object ProgramRunAnnotator {
  /** The run `run` of the graded answer, as a grader reads it from `evidence`: the recorded one, else a new one. */
  def read(evidence: GradingEvidence[ProgrammingState], run: ProgramRunConfig): Future[ProgramRun] =
    evidence.annotations.fold(Future.failed[ProgramRun](SerializedException("The program run cannot be read here"))) {
      _.annotation(ProgramRunFormat, AnnotationRequest.RunProgram(run), force = true)
    }
}
