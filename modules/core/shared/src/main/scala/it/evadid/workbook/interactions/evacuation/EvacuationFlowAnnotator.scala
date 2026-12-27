package it.evadid.workbook.interactions.evacuation

import it.evadid.evacuation.evacuationFlow.algorithm.strategy.EvacuationFlowStrategy
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest, WorkbookInteractionAnnotator}
import it.evadid.workbook.abstractions.feedback.FeedbackRun
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.EvacuationFlowResultFormat

/** Simulates a flow evacuation scenario with the strategy a request names ([[EvacuationFlowAnnotator.strategyOf]]) and
  * annotates it with the result; only on request, as the player asks for the strategy it shows.
  */
final case class EvacuationFlowAnnotator() extends WorkbookInteractionAnnotator[EvacuationFlowScenario, EvacuationFlowResult] {
  val format: AnnotationFormat[EvacuationFlowScenario, EvacuationFlowResult] = EvacuationFlowResultFormat

  def annotate(state: EvacuationFlowScenario, request: AnnotationRequest, execution: ExecutionContextInformation,
      partial: EvacuationFlowResult => Unit): FeedbackRun[EvacuationFlowResult] =
    FeedbackRun(EvacuationFlowResult.of(state.graph, EvacuationFlowAnnotator.strategyOf(request))(using execution.futureExecutionContext), () => ())
}

object EvacuationFlowAnnotator {
  val defaultStrategy: EvacuationFlowStrategy = EvacuationFlowStrategy.ClosestGoal

  /** The strategy `request` asks to simulate with: the named one, else the closest goal. */
  def strategyOf(request: AnnotationRequest): EvacuationFlowStrategy = request match {
    case AnnotationRequest.SimulateFlow(strategy) => strategy
    case _ => defaultStrategy
  }
}
