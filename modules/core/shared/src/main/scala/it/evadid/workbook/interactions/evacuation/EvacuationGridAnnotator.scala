package it.evadid.workbook.interactions.evacuation

import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest, WorkbookInteractionAnnotator}
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.EvacuationGridRunFormat
import it.evadid.workbook.abstractions.feedback.FeedbackRun

import scala.concurrent.ExecutionContext

/** Runs an evacuation experiment's floor with its settings and annotates it with what the run measures
  * ([[EvacuationRun]]); only on request, as the editor asks for it when simulating.
  */
final case class EvacuationGridAnnotator() extends WorkbookInteractionAnnotator[EvacuationExperiment, EvacuationMeasurement] {
  val format: AnnotationFormat[EvacuationExperiment, EvacuationMeasurement] = EvacuationGridRunFormat

  def annotate(state: EvacuationExperiment, request: AnnotationRequest, execution: ExecutionContextInformation,
      partial: EvacuationMeasurement => Unit): FeedbackRun[EvacuationMeasurement] = {
    given ExecutionContext = execution.futureExecutionContext

    FeedbackRun(EvacuationRun.of(state.floor, state.settings).map(_.result), () => ())
  }
}
