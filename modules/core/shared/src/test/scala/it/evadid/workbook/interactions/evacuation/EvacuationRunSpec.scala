package it.evadid.workbook.interactions.evacuation

import it.evadid.evacuation.core.datastructures.matrix.{MatrixPosition, Neighbourhood}
import it.evadid.evacuation.evacuationGrid.algorithm.escaping.strategies.ClosestGoalStrategy
import it.evadid.evacuation.evacuationGrid.algorithm.escaping.strategies.ClosestGoalStrategy.{CGSimInfo, CGStepInfo}
import it.evadid.evacuation.evacuationGrid.algorithm.escaping.{EvacuationStep, PersonOrderSelector}
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest}
import it.evadid.workbook.content.wip.CreateEvacuationWorkbook
import munit.FunSuite

import scala.concurrent.ExecutionContext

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

  private def run(plan: EvacuationFloorPlan, neighbourhood: EvacuationNeighbourhood = EvacuationNeighbourhood.Four): EvacuationRun = {
    val simulation = EvacuationRun.simulate(plan, neighbourhood)
    EvacuationRun(simulation, EvacuationRun.measure(plan, EvacuationSettings(neighbourhood), simulation))
  }

  test("the sports hall preset is the source's scenario and its locker and door variants evacuate repeatably") {
    val hall = CreateEvacuationWorkbook.sportsHall
    assertEquals((hall.cols, hall.rows, hall.peopleCount, hall.exitCount), (43, 16, 40, 4))
    def cells(xs: Range, ys: Seq[Int]) = for (x <- xs; y <- ys) yield (x, y)
    val withoutLockers = edited(hall, Nil, cells(24 to 27, List(6, 9)))
    val closedGaps = edited(hall, cells(28 to 29, List(6, 9)), Nil)
    val wideDoor = edited(hall, Nil, List((36, 6), (36, 9)))
    val narrowDoor = edited(hall, List((36, 7)), Nil)
    val runs = List(hall, withoutLockers, closedGaps, wideDoor, narrowDoor).map(plan => plan -> run(plan)).toMap
    for ((plan, simulated) <- runs) {
      assertEquals(simulated, run(plan))
      assertEquals(simulated.result.outcome, EvacuationOutcome.Evacuated)
      for (map <- simulated.simulation.states) assertEquals(map.persons.map(_.pos).size, map.persons.size)
    }
    // The step count that identifies the source's scenario (see the migration inventory).
    assertEquals(runs(hall).result.steps, 41)
    assert(runs(narrowDoor).result.steps > runs(hall).result.steps)
  }
  test("a corridor evacuates in physical movement steps without an extra exit-removal step") {
    val simulated = run(corridor)
    assertEquals(simulated.result.steps, 3)
    assertEquals(simulated.result.remainingPeople, 0)
    // Each step shows another floor, from the one before the run to the empty one at its end.
    val shown = (0 to 3).map(simulated.floorAfter)
    assertEquals(shown.distinct.size, 4)
    assertEquals((shown.head, shown.last.persons.size), (corridor.floorMap, 0))
  }
  test("the engine stops at a step budget and reports who remains") {
    def simulate(limit: Int) = EvacuationStep.calculateEvacuation(corridor.floorMap, Neighbourhood.neumann,
      ClosestGoalStrategy(PersonOrderSelector.getIdSelector[CGSimInfo, CGStepInfo], stableRoutes = true), limit)
    val simulation = simulate(1)
    assertEquals(simulation.steps.distinct.count(_ > 0), 1)
    assert(simulation.states.last.persons.nonEmpty)
    intercept[IllegalArgumentException](simulate(0))
  }
  test("blocked or exit-free scenarios keep their people and are reported blocked") {
    for (plan <- List(EvacuationFloorPlan.sketched("P##E"), EvacuationFloorPlan.sketched("PP.."))) {
      val simulated = run(plan)
      assert(simulated.simulation.states.last.persons.nonEmpty)
      assertEquals(simulated.result.outcome, EvacuationOutcome.Blocked)
    }
  }
  test("zero-person and initially-safe scenarios succeed without movement steps") {
    for (plan <- List(EvacuationFloorPlan.sketched("...E"), EvacuationFloorPlan.sketched("...S"))) {
      val simulated = run(plan)
      assertEquals(simulated.floorAfter(0), simulated.simulation.states.last)
      assertEquals(simulated.result.steps, 0)
      assertEquals(simulated.result.outcome, EvacuationOutcome.Evacuated)
    }
  }
  test("four versus eight neighbours change the steps, also in the diagonal audit preset") {
    val neighbourhoods = List(EvacuationNeighbourhood.Four, EvacuationNeighbourhood.Eight)
    assertEquals(neighbourhoods.map(run(EvacuationFloorPlan.sketched("P.", ".E"), _).result.steps), List(2, 1))
    assertEquals(neighbourhoods.map(run(CreateEvacuationWorkbook.diagonalRoom, _).result.steps), List(8, 4))
  }
  test("the annotation holds what the run of the floor and settings measures, whatever runs are recorded") {
    given ExecutionContext = ExecutionContext.global

    val settings = EvacuationSettings(speedMetresPerSecond = 2)
    val experiment = EvacuationExperiment(corridor, settings)
    val format = AnnotationFormat.EvacuationGridRunFormat
    for {
      measured <- EvacuationGridAnnotator().annotate(experiment, AnnotationRequest.OfAnswer, ExecutionContextInformation.default, _ => ()).result
      shown <- EvacuationRun.of(measured)
    } yield {
      assertEquals(measured, run(corridor).result.copy(settings = settings))
      assertEquals(shown, run(corridor).copy(result = measured))
      assert(format.answers(experiment.record(measured), measured, AnnotationRequest.OfAnswer))
      assert(!format.answers(experiment.copy(settings = EvacuationSettings()), measured, AnnotationRequest.OfAnswer))
      assertEquals(format.empty(experiment, AnnotationRequest.OfAnswer).remainingPeople, corridor.peopleCount)
      assertEquals(format.empty(EvacuationExperiment.initial, AnnotationRequest.OfAnswer).outcome, EvacuationOutcome.Evacuated)
    }
  }
  test("a measurement takes the learner's trimmed label") {
    assertEquals(run(corridor).measurement("  Completed  ").label, "Completed")
  }
  test("thin walls drawn between cells block the way, also diagonally, and a gap lets people through") {
    val walled = DrawnFloor.drawn(
      "      ",
      " P|. E",
      "      ")
    val door = DrawnFloor.drawn(
      " - -  ",
      " P . E",
      "      ")
    assertEquals(run(walled).result.outcome, EvacuationOutcome.Blocked)
    assertEquals(run(door).result.steps, 2)
    // Walls closing a corner also block the diagonal step past it.
    val corner = DrawnFloor.drawn("      ", " P|.  ", " -    ", " . . E", "      ")
    assertEquals(run(corner, EvacuationNeighbourhood.Eight).result.outcome, EvacuationOutcome.Blocked)
  }
  test("the real buildings decode as they are kept and evacuate everyone") {
    val buildings = List(EvacuationBuildings.whiteHouse -> (106, 74, 124), EvacuationBuildings.didacticsCentre -> (303, 177, 300),
      EvacuationBuildings.libraryCentre -> (217, 491, 400))
    for ((scenario, (cols, rows, people)) <- buildings) {
      val plan = EvacuationFloorPlan(scenario)
      assertEquals((plan.cols, plan.rows, plan.peopleCount), (cols, rows, people))
      assertEquals(run(plan).result.outcome, EvacuationOutcome.Evacuated)
    }
  }
}
