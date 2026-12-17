package it.evadid.evacuation.evacuationGrid.algorithm.escaping

case class EvacuationMetaData(success: Boolean, executionTimeInMs: Long, neighbourhoodFunc: String, strategyName: String) {

}

object EvacuationMetaData {

  def apply(eva: Evacuation, executionTimeInMs: Long, neighbourhoodFunc: String, strategyName: String): EvacuationMetaData = {
    if (eva == null || eva.states.isEmpty || eva.states.last.persons.nonEmpty) {
      EvacuationMetaData(false, executionTimeInMs, neighbourhoodFunc, strategyName)
    } else {
      EvacuationMetaData(true, executionTimeInMs, neighbourhoodFunc, strategyName)
    }
  }

}