package it.evadid.evacuation.evacuationFlow.algorithm.routing

import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaPerson

case class CapacityInformation(onPosition: Seq[EvaPerson], maxCapacity: Int)
