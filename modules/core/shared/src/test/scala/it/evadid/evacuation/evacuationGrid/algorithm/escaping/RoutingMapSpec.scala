package it.evadid.evacuation.evacuationGrid.algorithm.escaping

import it.evadid.evacuation.core.datastructures.matrix.Neighbourhood
import it.evadid.workbook.content.wip.CreateEvacuationWorkbook
import it.evadid.workbook.interactions.evacuation.EvacuationFloorPlan
import munit.FunSuite

class RoutingMapSpec extends FunSuite {
  test("the ways to the closest exits are the shortest of the ways to all exits") {
    val floors = List(CreateEvacuationWorkbook.sportsHall, CreateEvacuationWorkbook.diagonalRoom,
      EvacuationFloorPlan.sketched("E..#.", ".#...", "...#E", "#.#..", "E...."), EvacuationFloorPlan.sketched("P#E"))
    for (plan <- floors; neighbourhood <- List(Neighbourhood.neumann, Neighbourhood.moore)) {
      val all = RoutingMap.toAllExits(plan.floorMap, neighbourhood).onlyPathsWithRelativelength(1.0).getRawMap
      val closest = RoutingMap.toClosestExits(plan.floorMap, neighbourhood).getRawMap
      assertEquals(closest.keys().toSet, all.keys().toSet)
      for (cell <- all.keys()) assertEquals(closest(cell).toSet, all(cell).toSet, cell)
    }
  }
}
