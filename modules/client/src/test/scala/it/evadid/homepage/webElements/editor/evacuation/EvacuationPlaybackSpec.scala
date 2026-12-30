package it.evadid.homepage.webElements.editor.evacuation

import it.evadid.evacuation.core.datastructures.matrix.Neighbourhood
import it.evadid.evacuation.evacuationGrid.algorithm.escaping.*
import it.evadid.evacuation.evacuationGrid.algorithm.escaping.strategies.ClosestGoalStrategy
import it.evadid.evacuation.evacuationGrid.algorithm.escaping.strategies.ClosestGoalStrategy.{CGSimInfo, CGStepInfo}
import it.evadid.homepage.webElements.editor.evacuation.grid.control.modes.ScenarioPlayerMode
import it.evadid.workbook.interactions.evacuation.*
import com.raquo.laminar.api.L.Val
import munit.FunSuite

class EvacuationPlaybackSpec extends FunSuite {
  private val corridor = EvacuationFloorPlan.sketched("PP.E")

  private def controller = new EvacuationPlayback(Val(1))

  private def simulate(plan: EvacuationFloorPlan, limit: Int = 250) = EvacuationStep.calculateEvacuation(
    plan.floorMap, Neighbourhood.neumann,
    ClosestGoalStrategy(PersonOrderSelector.getIdSelector[CGSimInfo, CGStepInfo], stableRoutes = true), limit)

  test("engine stops at an explicit step budget and reports remaining persons") {
    val simulation = simulate(corridor, 1)
    assertEquals(simulation.steps.distinct.count(_ > 0), 1)
    assert(simulation.states.last.persons.nonEmpty)
    intercept[IllegalArgumentException](simulate(corridor, 0))
  }
  test("local player navigates, clamps invalid indices and restores only its injected floor") {
    val simulation = simulate(corridor)
    var shown = simulation.states.head
    var failed = false
    val mode = ScenarioPlayerMode(simulation.initialState, simulation, EvacuationMetaData(simulation, 0, "four", "stable"),
      map => shown = map, () => false, () => 0, () => (), () => failed = true)
    mode.changeStatus(_ => Int.MaxValue)
    assertEquals(shown, simulation.states.last)
    mode.changeStatus(_ => -100)
    assertEquals(shown, simulation.states.head)
    mode.changeStatus(simulation.nextStep)
    assert(mode.currentStateIndex > 0)
    mode.onLeavingMode()
    assertEquals(shown, simulation.initialState)
    mode.onEnteringMode()
    assert(!failed)
    assertEquals(mode.getDrawingInformation(), Map.empty)
  }
  test("playback records only at the end and independently supports reset/back/forward") {
    val player = controller
    player.prepare(EvacuationExperiment(corridor))
    intercept[IllegalArgumentException](player.measurement("Too early"))
    player.next();
    assertEquals(player.step.now(), 1)
    player.previous();
    assertEquals(player.step.now(), 0)
    while (!player.atEnd.now()) player.next()
    val run = player.measurement("  Completed  ")
    assertEquals(run.label, "Completed")
    assertEquals(run.steps, 3)
    assertEquals(run.remainingPeople, 0)
    assertEquals(run.floor, corridor)
    player.reset();
    assertEquals(player.step.now(), 0)
    assert(!player.atEnd.now())
    player.clear();
    assert(!player.ready.now())
  }
  test("browser preparation budgets reject oversized scenarios before creating playback") {
    for (plan <- List(EvacuationFloorPlan.empty(41, 40), EvacuationFloorPlan.sketched(Seq.fill(13)("P" * 12) *))) {
      val player = controller
      assert(!player.prepare(EvacuationExperiment(plan)))
      assert(!player.ready.now())
    }
  }
}
