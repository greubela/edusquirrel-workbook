package it.evadid.evacuation.evacuationFlow.algorithm.strategy

import it.evadid.evacuation.evacuationFlow.algorithm.routing.FlowStrategy
import upickle.default.ReadWriter
import upickle.implicits.key

/** The routing strategies a flow evacuation can be simulated with, as the original application offers them; each one's
  * result is its own annotation. `textKey` names its label in the digital workbook's language map.
  */
enum EvacuationFlowStrategy(val textKey: String) derives ReadWriter {
  /** Everyone heads for the closest exit and waits when its way is full. */
  @key("ClosestGoal")
  case ClosestGoal extends EvacuationFlowStrategy("evacuationFlowStrategyClosestGoal")
  /** People take a free way that is at most 30 % longer than the shortest one. */
  @key("MultipleGoal30")
  case MultipleGoal30 extends EvacuationFlowStrategy("evacuationFlowStrategyMultipleGoal30")
  /** People take a free way that is at most 50 % longer than the shortest one. */
  @key("MultipleGoal50")
  case MultipleGoal50 extends EvacuationFlowStrategy("evacuationFlowStrategyMultipleGoal50")

  def flowStrategy: FlowStrategy = this match {
    case ClosestGoal => ClosestGoalStrategy
    case MultipleGoal30 => MultipleGoalStrategy(1.3)
    case MultipleGoal50 => MultipleGoalStrategy(1.5)
  }
}
