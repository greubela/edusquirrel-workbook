package it.evadid.workbook.interactions.evacuation

import it.evadid.workbook.abstractions.ElementId

import it.evadid.evacuation.core.graphic.spritemap.{EvaSpriteMaps, SpriteMapResourceIdentifier}
import it.evadid.evacuation.evacuationGrid.io.FloorMapIO
import it.evadid.workbook.serialization.WorkbookElementFactory
import munit.FunSuite
import scala.util.Try
import upickle.default.*

class EvacuationFloorPlanSpec extends FunSuite {
  test("scenarios must decode in a supported sprite map and in evacuationGrid's canonical form") {
    for (scenario <- List("", "default16", "default16:x:null", "unknown16:AAAA:null"))
      intercept[IllegalArgumentException](EvacuationFloorPlan(scenario))
    val small = EvaSpriteMaps.load(SpriteMapResourceIdentifier.getFrom("default5").get).get
    val unsupported = FloorMapIO(small).serialize(EvacuationFloorPlan.sketched("P.E").floorMap)
    intercept[IllegalArgumentException](EvacuationFloorPlan(unsupported))
    assertEquals(EvacuationFloorPlan.fromScenario(unsupported).get, EvacuationFloorPlan.sketched("P.E"))
    assertEquals(EvacuationFloorPlan.empty(64, 64).cols * EvacuationFloorPlan.empty(64, 64).rows, 4096)
  }
  test("a drawing's walls on the right or bottom border are rejected instead of lost") {
    intercept[IllegalArgumentException](EvacuationFloorPlan.drawn("   ", " .|", "   "))
    intercept[IllegalArgumentException](EvacuationFloorPlan.drawn("   ", " .", " -"))
    assertEquals(EvacuationFloorPlan.drawn("    ", " .|", " -", " .", "").cols, 2)
  }
  test("people are written in position order, so equal floors have one scenario") {
    val plan = EvacuationFloorPlan.sketched("PP.", "P#E")
    val reordered = plan.floorMap.copy(persons = plan.floorMap.persons.toList.reverse.zipWithIndex
      .map((person, id) => person.copy(id = id)).toSet)
    assertEquals(EvacuationFloorPlan.of(plan.spriteMap, reordered), plan)
    assertEquals(EvacuationFloorPlan(plan.scenario), plan)
  }
  test("the workbook supports the sprite maps whose images it ships, and no unknown ones") {
    assert(EvacuationFloorPlan.fromScenario("topdown48f:AQMAAQwDAAEIAwABYAEBYIU=:AA==").isFailure)
    assertEquals(EvacuationFloorPlan.spriteMaps.map(_.id), List("default16", "topdown32"))
  }
  test("requirements count actual people and exit cells, including boundary values") {
    val empty = EvacuationFloorPlan.sketched("..")
    val complete = EvacuationFloorPlan.sketched("EP")
    assertEquals((complete.peopleCount, complete.exitCount), (1, 1))
    assert(!EvacuationFloorRequirements().isSatisfiedBy(empty))
    assert(!EvacuationFloorRequirements().isSatisfiedBy(EvacuationFloorPlan.sketched("E.")))
    assert(!EvacuationFloorRequirements().isSatisfiedBy(EvacuationFloorPlan.sketched(".P")))
    assert(EvacuationFloorRequirements().isSatisfiedBy(complete))
    assert(!EvacuationFloorRequirements(minPeople = 2).isSatisfiedBy(complete))
    assert(EvacuationFloorRequirements(0, 0).isSatisfiedBy(empty))
    intercept[IllegalArgumentException](EvacuationFloorRequirements(-1, 0))
    intercept[IllegalArgumentException](EvacuationFloorRequirements(0, -1))
  }
  test("saved answers round-trip and malformed persisted data is rejected") {
    val floor = EvacuationFloorPlan.sketched("P#", "S.")
    val interaction = EvacuationConstructFloorInteraction(ElementId("floor"), floor)
    assertEquals(interaction.interactionFormat.stateSerializer.deserialize(interaction.interactionFormat.stateSerializer.serialize(floor)), floor)
    assert(interaction.isPassed(floor))
    val bad = writeJs(floor)
    bad("scenario") = ujson.Str(floor.scenario.reverse)
    assert(Try(read[EvacuationFloorPlan](bad)).isFailure)
    for (serializer <- List(WorkbookElementFactory.serializerRefBasedJson, WorkbookElementFactory.serializerConstructorLike))
      assertEquals(serializer.deserialize(serializer.serialize(interaction)), interaction)
  }
}
