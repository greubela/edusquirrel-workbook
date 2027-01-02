package it.evadid.evacuation.evacuationGrid.algorithm.escaping

import it.evadid.evacuation.evacuationGrid.model.EvaFloorMap

/** A simulated grid evacuation: every micro state and the indices where a macro step begins. */
case class Evacuation(initialState: EvaFloorMap, states: List[EvaFloorMap], steps: List[Int])
