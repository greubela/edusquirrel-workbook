package it.evadid.evacuation.evacuationFlow.algorithm.events.traits

import it.evadid.evacuation.evacuationFlow.algorithm.routing.EvacuationState

trait SimulationStateVisualizer {

  def visualizeSituation(currentTime: Long, evacuationState: EvacuationState): Unit

}
