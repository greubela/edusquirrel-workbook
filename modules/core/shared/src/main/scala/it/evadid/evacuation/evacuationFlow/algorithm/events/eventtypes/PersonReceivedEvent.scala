package it.evadid.evacuation.evacuationFlow.algorithm.events.eventtypes

import it.evadid.evacuation.evacuationFlow.algorithm.events.traits.PersonEvent
import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaGraphTypes.{EvaEdge, EvaGraph}
import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaPerson

case class PersonReceivedEvent(person: EvaPerson, edge: EvaEdge, graph: EvaGraph, eventStartTimestamp: Long, val simulationStartedTimestampInMs: Long) extends PersonEvent {
  override def toString: String = {
    "PRE(person = " + person.seed + ", pos: " + edge + ", time: " + eventStartTimestamp + ")"
  }

}