package it.evadid.evacuation.evacuationFlow.graphic.drawer.traits

import it.evadid.evacuation.evacuationFlow.algorithm.events.traits.PersonEvent
import it.evadid.evacuation.evacuationFlow.algorithm.routing.CapacityInformation
import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaGraphTypes.EvaEdge
import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaPerson

trait StatedEdgeDrawer {

  def drawEdges(curSimulationTime: Long, edgeInformation: Map[EvaEdge, CapacityInformation], lastEvents: Map[EvaPerson, PersonEvent]): Unit

}


