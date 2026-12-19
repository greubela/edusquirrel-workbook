package it.evadid.workbook.interactions.evacuation

import it.evadid.evacuation.core.datastructures.matrix.Neighbourhood
import it.evadid.evacuation.evacuationGrid.algorithm.escaping.strategies.ClosestGoalStrategy
import it.evadid.evacuation.evacuationGrid.algorithm.escaping.strategies.ClosestGoalStrategy.{CGSimInfo, CGStepInfo}
import it.evadid.evacuation.evacuationGrid.algorithm.escaping.{Evacuation, EvacuationStep, PersonOrderSelector}

/** The simulated evacuation of an experiment's floor with its settings, and what it measures. `result` is labelled
  * `"Run"` until the learner names it ([[measurement]]).
  */
case class EvacuationRun(simulation: Evacuation, neighbourhood: Neighbourhood, result: EvacuationMeasurement) {
  /** The movement steps taken up to the simulation state at `stateIndex`. */
  def stepsUntil(stateIndex: Int): Int = simulation.steps.distinct.count(i => i > 0 && i <= stateIndex)

  def isLastState(stateIndex: Int): Boolean = stateIndex == simulation.states.size - 1

  /** The run's result under the learner's `label`. */
  def measurement(label: String): EvacuationMeasurement = result.copy(label = label.trim)
}

object EvacuationRun {
  /** Simulation budgets: runs happen in the browser's main thread. */
  val maxCells = 1600
  val maxPeople = 150
  val strategyName = "closest goal / stable order"

  def withinBudget(floor: EvacuationFloorPlan): Boolean = floor.cols * floor.rows <= maxCells && floor.peopleCount <= maxPeople

  /** Everyone moves to the closest exit in a stable order, for at most [[EvacuationExperiment.maxSteps]] steps; the
    * outcome is `Evacuated` if nobody remains, `StepLimit` if the steps ran out, else `Blocked`. `None` if the floor
    * exceeds the budget.
    */
  def of(experiment: EvacuationExperiment): Option[EvacuationRun] = Option.when(withinBudget(experiment.floor)) {
    val neighbours = if (experiment.settings.neighbourhood == EvacuationNeighbourhood.Four) Neighbourhood.neumann else Neighbourhood.moore
    val strategy = ClosestGoalStrategy(PersonOrderSelector.getIdSelector[CGSimInfo, CGStepInfo], stableRoutes = true)
    val simulation = EvacuationStep.calculateEvacuation(experiment.floor.floorMap, neighbours, strategy, EvacuationExperiment.maxSteps)
    val totalSteps = simulation.steps.distinct.count(_ > 0)
    val remaining = simulation.states.last.persons.size
    val outcome = if (remaining == 0) EvacuationOutcome.Evacuated
    else if (totalSteps >= EvacuationExperiment.maxSteps) EvacuationOutcome.StepLimit else EvacuationOutcome.Blocked
    EvacuationRun(simulation, neighbours, EvacuationMeasurement("Run", experiment.floor, experiment.settings, totalSteps, remaining, outcome))
  }
}
