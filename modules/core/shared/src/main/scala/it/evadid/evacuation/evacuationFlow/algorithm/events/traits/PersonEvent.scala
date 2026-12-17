package it.evadid.evacuation.evacuationFlow.algorithm.events.traits

import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaGraphTypes.EvaGraph
import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaPerson

trait PersonEvent extends Event {
  def person: EvaPerson

  def eventStartTimestamp: Long

  def simulationStartedTimestampInMs: Long

  def graph: EvaGraph
}

object PersonEvent {

  import it.evadid.evacuation.evacuationFlow.algorithm.events.eventtypes.*

}

