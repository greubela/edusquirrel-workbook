package it.evadid.workbook.interactions.evacuation

import it.evadid.core.datastructures.storage.{AsyncCacheFunction, EvaDataCache}
import it.evadid.core.util.concurrent.NextTask
import it.evadid.core.util.logging.derived.ConsoleLogger
import it.evadid.evacuation.core.datastructures.matrix.Neighbourhood
import it.evadid.evacuation.evacuationGrid.algorithm.escaping.strategies.ClosestGoalStrategy
import it.evadid.evacuation.evacuationGrid.algorithm.escaping.strategies.ClosestGoalStrategy.{CGSimInfo, CGStepInfo}
import it.evadid.evacuation.evacuationGrid.algorithm.escaping.{Evacuation, EvacuationStep, PersonOrderSelector}
import it.evadid.evacuation.evacuationGrid.model.EvaFloorMap

import scala.concurrent.{ExecutionContext, Future}

/** The simulated evacuation of an experiment's floor with its settings, and what it measures. `result` is labelled
  * `"Run"` until the learner names it ([[measurement]]).
  */
case class EvacuationRun(simulation: Evacuation, result: EvacuationMeasurement) {
  /** The floor after each movement step, first before any; the last one is the run's end. */
  private val floors: Vector[EvaFloorMap] =
    ((0 +: EvacuationRun.movementSteps(simulation)).init.map(simulation.states) :+ simulation.states.last).toVector

  /** The floor after `step` of the `result.steps` movement steps. */
  def floorAfter(step: Int): EvaFloorMap = floors(step)

  /** The run's result under the learner's `label`. */
  def measurement(label: String): EvacuationMeasurement = result.copy(label = label.trim)
}

object EvacuationRun {
  /** The two simulations computed last, so that the annotation ([[EvacuationGridAnnotator]]) and the player that shows it
    * simulate once and changing the neighbourhood back needs no new one; no more, as those of large buildings are large.
    * Each starts in a later task, so that the page can first draw that it is being computed.
    */
  private val simulations = EvaDataCache[(EvacuationFloorPlan, EvacuationNeighbourhood), Evacuation](ConsoleLogger("EvacuationGridSimulations"),
    AsyncCacheFunction((floor, neighbourhood) => NextTask().map(_ => simulate(floor, neighbourhood))(using ExecutionContext.global)), capacity = Some(2))

  /** Runs `floor` with `settings` and measures it. */
  def measured(floor: EvacuationFloorPlan, settings: EvacuationSettings)(using ExecutionContext): Future[EvacuationMeasurement] =
    simulations.loadAsFuture((floor, settings.neighbourhood)).map(measure(floor, settings, _))

  /** The run that `result` measured, to be played. */
  def of(result: EvacuationMeasurement)(using ExecutionContext): Future[EvacuationRun] =
    simulations.loadAsFuture((result.floor, result.settings.neighbourhood)).map(EvacuationRun(_, result))

  /** What `simulation` of `floor` with `settings` measures: the outcome is `Evacuated` if nobody remains, `StepLimit` if
    * the steps ran out, else `Blocked`.
    */
  def measure(floor: EvacuationFloorPlan, settings: EvacuationSettings, simulation: Evacuation): EvacuationMeasurement = {
    val totalSteps = movementSteps(simulation).size
    val remaining = simulation.states.last.persons.size
    val outcome = if (remaining == 0) EvacuationOutcome.Evacuated
    else if (totalSteps >= EvacuationExperiment.maxSteps) EvacuationOutcome.StepLimit else EvacuationOutcome.Blocked
    EvacuationMeasurement(unnamed, floor, settings, totalSteps, remaining, outcome)
  }

  /** Everyone moves to the closest exit in a stable order, for at most [[EvacuationExperiment.maxSteps]] steps; at once,
    * in the caller's thread.
    */
  def simulate(floor: EvacuationFloorPlan, neighbourhood: EvacuationNeighbourhood): Evacuation =
    EvacuationStep.calculateEvacuation(floor.floorMap, neighbours(neighbourhood),
      ClosestGoalStrategy(PersonOrderSelector.getIdSelector[CGSimInfo, CGStepInfo], stableRoutes = true), EvacuationExperiment.maxSteps)

  /** What a run of `floor` measures before it is simulated: nobody has moved. */
  def pending(floor: EvacuationFloorPlan, settings: EvacuationSettings): EvacuationMeasurement =
    EvacuationMeasurement(unnamed, floor, settings, 0, floor.peopleCount,
      if (floor.peopleCount == 0) EvacuationOutcome.Evacuated else EvacuationOutcome.Blocked)

  /** The states of `simulation` its movement steps end at; a step in which nobody moved is none. */
  private def movementSteps(simulation: Evacuation): List[Int] = simulation.steps.distinct.filter(_ > 0)

  private val unnamed = "Run"

  private def neighbours(neighbourhood: EvacuationNeighbourhood): Neighbourhood = neighbourhood match {
    case EvacuationNeighbourhood.Four => Neighbourhood.neumann
    case EvacuationNeighbourhood.Eight => Neighbourhood.moore
  }
}
