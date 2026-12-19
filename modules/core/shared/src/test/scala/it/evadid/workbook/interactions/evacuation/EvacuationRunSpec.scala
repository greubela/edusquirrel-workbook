package it.evadid.workbook.interactions.evacuation

import it.evadid.evacuation.core.datastructures.matrix.MatrixPosition
import it.evadid.evacuation.evacuationGrid.algorithm.escaping.EvacuationMetaData
import it.evadid.workbook.content.wip.CreateEvacuationWorkbook
import munit.FunSuite

class EvacuationRunSpec extends FunSuite {
  private val corridor = EvacuationFloorPlan.sketched("PP.E")

  /** `plan` with walls at `walls` and plain floor at `floors`. */
  private def edited(plan: EvacuationFloorPlan, walls: Seq[(Int, Int)], floors: Seq[(Int, Int)]): EvacuationFloorPlan = {
    val wall = plan.spriteMap.tiles.find(_.name == "closed").get
    val cells = walls.map(_ -> wall) ++ floors.map(_ -> plan.spriteMap.defaultEmpty)
    EvacuationFloorPlan.of(plan.spriteMap, cells.foldLeft(plan.floorMap) { case (map, ((x, y), sprite)) =>
      map.copy(floorMatrix = map.floorMatrix.replace(MatrixPosition(x, y).in(map.floorMatrix.dim), sprite))
    })
  }

  private def run(plan: EvacuationFloorPlan, neighbourhood: EvacuationNeighbourhood = EvacuationNeighbourhood.Four): EvacuationRun =
    EvacuationRun.of(EvacuationExperiment(plan, EvacuationSettings(neighbourhood))).get

  test("workbook comparison presets are bounded, repeatable and evacuate without discarding people") {
    val baseline = CreateEvacuationWorkbook.lockerHall
    val removed = edited(baseline, Nil, List((6, 3), (6, 5)))
    val filledGaps = edited(baseline, List((5, 3), (5, 5)), Nil)
    for (plan <- List(baseline, removed, filledGaps, CreateEvacuationWorkbook.narrowDoorHall)) {
      val simulated = run(plan)
      assertEquals(simulated, run(plan))
      assertEquals(simulated.result.outcome, EvacuationOutcome.Evacuated)
      assert(simulated.result.steps < EvacuationExperiment.maxSteps)
      for (map <- simulated.simulation.states) assertEquals(map.persons.map(_.pos).size, map.persons.size)
    }
  }
  test("a corridor evacuates in physical movement steps without an extra exit-removal step") {
    val simulated = run(corridor)
    assertEquals(simulated.result.steps, 3)
    assertEquals(simulated.result.remainingPeople, 0)
    assertEquals(simulated.stepsUntil(simulated.simulation.states.size - 1), 3)
    assert(EvacuationMetaData(simulated.simulation, 0, "neumann", "test").success)
  }
  test("blocked or exit-free scenarios keep their people and are reported blocked") {
    for (plan <- List(EvacuationFloorPlan.sketched("P##E"), EvacuationFloorPlan.sketched("PP.."))) {
      val simulated = run(plan)
      assert(simulated.simulation.states.last.persons.nonEmpty)
      assert(!EvacuationMetaData(simulated.simulation, 0, "neumann", "test").success)
      assertEquals(simulated.result.outcome, EvacuationOutcome.Blocked)
    }
  }
  test("zero-person and initially-safe scenarios succeed without movement steps") {
    for (plan <- List(EvacuationFloorPlan.sketched("...E"), EvacuationFloorPlan.sketched("...S"))) {
      val simulated = run(plan)
      assert(simulated.isLastState(0))
      assertEquals(simulated.result.steps, 0)
      assertEquals(simulated.result.outcome, EvacuationOutcome.Evacuated)
    }
  }
  test("four versus eight neighbours change the steps, also in the diagonal audit preset") {
    val neighbourhoods = List(EvacuationNeighbourhood.Four, EvacuationNeighbourhood.Eight)
    assertEquals(neighbourhoods.map(run(EvacuationFloorPlan.sketched("P.", ".E"), _).result.steps), List(2, 1))
    assertEquals(neighbourhoods.map(run(CreateEvacuationWorkbook.diagonalRoom, _).result.steps), List(8, 4))
  }
  test("a measurement takes the learner's trimmed label") {
    assertEquals(run(corridor).measurement("  Completed  ").label, "Completed")
  }
  test("floors beyond the budget are not simulated") {
    for (plan <- List(EvacuationFloorPlan.empty(41, 40), EvacuationFloorPlan.sketched(Seq.fill(13)("P" * 12) *)))
      assertEquals(EvacuationRun.of(EvacuationExperiment(plan)), None)
  }
}
