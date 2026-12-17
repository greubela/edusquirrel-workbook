package it.evadid.evacuation.evacuationFlow.algorithm.events.eventtypes

import it.evadid.evacuation.evacuationFlow.algorithm.events.traits.PersonEvent
import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaGraphTypes.EvaGraph
import it.evadid.evacuation.evacuationFlow.model.evagraph.{EvaPerson, Router}

case class PersonFinishedEvent(person: EvaPerson, router: Router, graph: EvaGraph, eventStartTimestamp: Long, val simulationStartedTimestampInMs: Long) extends PersonEvent {

  override def toString: String = {
    "PFE(person = " + person.seed + ", pos: " + router + ", time: " + eventStartTimestamp + ")"
  }

}