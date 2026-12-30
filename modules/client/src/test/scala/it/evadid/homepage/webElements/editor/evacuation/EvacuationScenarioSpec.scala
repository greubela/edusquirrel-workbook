package it.evadid.homepage.webElements.editor.evacuation

import it.evadid.evacuation.core.datastructures.matrix.*
import it.evadid.evacuation.core.graphic.sprites.traits.Sprite
import it.evadid.homepage.webElements.editor.evacuation.grid.control.modes.ScenarioEditorMode
import it.evadid.evacuation.evacuationGrid.model.EvaFloorMap
import it.evadid.workbook.interactions.evacuation.*
import munit.FunSuite

class EvacuationScenarioSpec extends FunSuite {
  private val sprites = EvacuationFloorPlan.empty(1, 1).spriteMap
  private val wall = sprites.tiles.find(_.name == "closed").get
  private val exit = sprites.tiles.find(_.name == "save_single").get
  private val person = sprites.persons.find(_.name == "person_male").get

  private def plan(map: EvaFloorMap): EvacuationFloorPlan = EvacuationFloorPlan.of(sprites, map)

  private def floor(rows: String*): EvaFloorMap = EvacuationFloorPlan.sketched(rows *).floorMap

  test("saved scenarios decode to evacuationGrid's real sprites and movement properties") {
    val sketched = EvacuationFloorPlan.sketched(".#E", "PSP")
    assertEquals(sketched.floorMap.persons.map(_.id), Set(0, 1, 2))
    assert(sketched.floorMap.floorMatrix.get(MatrixPosition(1, 0)).get.properties.isFullyClosed())
    assert(sketched.floorMap.floorMatrix.get(MatrixPosition(2, 0)).get.isSave)
    assertEquals(sketched.exitCount, 2)
    assertEquals(plan(sketched.floorMap), sketched)
  }
  test("injected evacuationGrid mode edits only its own floor, toggles persons and paints any sprite") {
    var first = floor("..", "..")
    val other = floor("..", "..")
    var selected: Option[Sprite] = None
    val mode = ScenarioEditorMode(() => first, updated => first = updated, () => sprites, () => (), () => selected)
    val pos = first.floorMatrix.dim.positions.head

    def click(): Unit = mode.mainAreaTileMapController.onMouseClickingOnTile(pos)

    selected = Some(person)
    click()
    assertEquals(plan(first), EvacuationFloorPlan.sketched("P.", ".."))
    click();
    assertEquals(first.persons.size, 0)
    selected = Some(wall)
    click()
    assertEquals(plan(first), EvacuationFloorPlan.sketched("#.", ".."))
    selected = Some(exit)
    click()
    assertEquals(plan(first).exitCount, 1)
    assertEquals(plan(other), EvacuationFloorPlan.sketched("..", ".."))
    selected = None
    click()
    assertEquals(plan(first).exitCount, 1)
  }
  test("locked injected mode refuses painting and resizing, and the dimension limit is enforced") {
    var current = floor("..", "..")
    var locked = true
    var selected: Option[Sprite] = None
    val mode = ScenarioEditorMode(() => current, updated => current = updated, () => sprites, () => (), () => selected, () => !locked, Some(3))
    selected = Some(exit)
    mode.mainAreaTileMapController.onMouseClickingOnTile(current.floorMatrix.dim.positions.head)
    mode.handleExtend(true, true, false, false)
    mode.handleShrink(true, true, false, false)
    assertEquals(plan(current), EvacuationFloorPlan.sketched("..", ".."))
    locked = false
    mode.handleExtend(false, false, true, true)
    assertEquals(current.floorMatrix.dim, MatrixDimension(3, 3))
    mode.handleExtend(false, false, true, true)
    assertEquals(current.floorMatrix.dim, MatrixDimension(3, 3))
  }
  test("extending top and left translates people and uses the sprite map's empty tile") {
    val small = floor("P.", ".P")
    val bigger = small.extendMatrix(true, true, false, false, sprites.defaultEmpty)
    assertEquals(plan(bigger), EvacuationFloorPlan.sketched("...", ".P.", "..P"))
    assertEquals(plan(bigger.shrinkMatrix(true, true, false, false)), plan(small))
  }
  test("shrinking two rows and columns to one shifts survivors and removes cropped people") {
    val full = floor("PP", "PP")
    val smaller = full.shrinkMatrix(true, true, false, false)
    assertEquals(smaller.persons.size, 1)
    assertEquals(smaller.persons.head.pos.cPos, MatrixPosition(0, 0))
    assertEquals(smaller.persons.head.id, full.persons.find(_.pos.cPos == MatrixPosition(1, 1)).get.id)
    assertEquals(smaller.shrinkMatrix(true, true, true, true), smaller)
  }
  test("removing bottom and right drops occupants without moving remaining people") {
    assertEquals(plan(floor("P.", ".P").shrinkMatrix(false, false, true, true)), EvacuationFloorPlan.sketched("P"))
  }
  test("injected hover redraws locally and stale or out-of-range clicks are ignored") {
    var current = floor("..", "..")
    var redraws = 0
    var selected: Option[Sprite] = None
    val mode = ScenarioEditorMode(() => current, updated => current = updated, () => sprites, () => redraws += 1, () => selected)
    val oldPos = current.floorMatrix.dim.positions.head
    val controller = mode.mainAreaTileMapController
    controller.onMouseEnteringTileMap(oldPos)
    assertEquals(redraws, 1)
    assertEquals(mode.getOverlays().size, 1)
    controller.onMouseLeavingTileMap(oldPos)
    assertEquals(redraws, 2)
    assertEquals(mode.getOverlays().size, 0)
    selected = Some(exit)
    mode.handleExtend(false, false, true, false)
    controller.onMouseClickingOnTile(oldPos)
    controller.onMouseClickingOnTile(MatrixPosition(-1, 0).in(current.floorMatrix.dim))
    assertEquals(plan(current).exitCount, 0)
  }
  test("evacuationGrid's presets load into the workbook's sprite maps") {
    for ((key, scenario) <- ScenarioEditor.presets)
      assert(EvacuationFloorPlan.fromScenario(scenario).isSuccess, s"$key: ${EvacuationFloorPlan.fromScenario(scenario)}")
  }

}
