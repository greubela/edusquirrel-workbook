package it.evadid.workbook.interactions.evacuation

import it.evadid.core.datastructures.storage.{EvaDataCache, SyncCacheFunction}
import it.evadid.evacuation.evacuationFlow.algorithm.events.eventtypes.{PersonFinishedEvent, PersonSentEvent}
import it.evadid.evacuation.evacuationFlow.algorithm.routing.EvacuationFlowSimulation
import it.evadid.evacuation.evacuationFlow.algorithm.strategy.EvacuationFlowStrategy
import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaGraphModel
import it.evadid.core.util.logging.derived.ConsoleLogger
import upickle.default.ReadWriter

import scala.concurrent.{ExecutionContext, Future}

/** How a scenario evacuates with one strategy: when the last person arrived (or nobody could move any more), how many
  * people there were, how many times someone set off along a connection, and when each evacuated person reached an
  * exit, in order. An annotation of the scenario ([[it.evadid.workbook.abstractions.annotation.AnnotationFormat.EvacuationFlowResultFormat]]).
  */
case class EvacuationFlowResult(strategy: EvacuationFlowStrategy, durationInMs: Long, people: Int, movementEvents: Int,
    arrivalsInMs: Seq[Long]) derives ReadWriter {

  def evacuated: Int = arrivalsInMs.size

  def evacuatedAt(timeInMs: Long): Int = arrivalsInMs.count(_ <= timeInMs)

  def everyoneEvacuated: Boolean = evacuated == people
}

object EvacuationFlowResult {
  /** A result before its simulation finished. */
  def pending(strategy: EvacuationFlowStrategy, graph: EvaGraphModel): EvacuationFlowResult =
    EvacuationFlowResult(strategy, 0, graph.peopleCount, 0, Nil)

  /** Simulations of recent graphs, so the annotation and the player that animates it simulate once. */
  private val simulations = EvaDataCache[(EvaGraphModel, EvacuationFlowStrategy), EvacuationFlowSimulation](
    ConsoleLogger("EvacuationFlowSimulations"),
    SyncCacheFunction((graph, strategy) => EvacuationFlowSimulation.simulateEvacuation(graph, strategy.flowStrategy)), capacity = Some(8))

  def simulation(graph: EvaGraphModel, strategy: EvacuationFlowStrategy)(using ExecutionContext): Future[EvacuationFlowSimulation] =
    simulations.loadAsFuture((graph, strategy))

  def of(graph: EvaGraphModel, strategy: EvacuationFlowStrategy)(using ExecutionContext): Future[EvacuationFlowResult] =
    simulation(graph, strategy).map(of(graph, strategy, _))

  def of(graph: EvaGraphModel, strategy: EvacuationFlowStrategy, run: EvacuationFlowSimulation): EvacuationFlowResult = {
    val events = run.getStates().last.handledEvents
    EvacuationFlowResult(strategy, run.durationInMs, graph.peopleCount, events.count(_.isInstanceOf[PersonSentEvent]),
      events.collect { case finished: PersonFinishedEvent => finished.eventStartTimestamp }.sorted)
  }
}
