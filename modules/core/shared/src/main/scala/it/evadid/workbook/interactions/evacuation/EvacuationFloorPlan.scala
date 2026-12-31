package it.evadid.workbook.interactions.evacuation

import it.evadid.evacuation.core.datastructures.matrix.{Matrix, MatrixDimension, MatrixPosition}
import it.evadid.evacuation.core.graphic.spritemap.{EvaSpriteMap, EvaSpriteMaps, SpriteMapResourceIdentifier}
import it.evadid.evacuation.core.graphic.sprites.traits.{FloorSprite, PersonSprite}
import it.evadid.evacuation.evacuationGrid.io.FloorMapIO
import it.evadid.evacuation.evacuationGrid.model.{EvaFloorMap, FloorMatrix, Person}
import it.evadid.core.datastructures.storage.{EvaDataCache, SyncCacheFunction}
import it.evadid.core.util.logging.derived.ConsoleLogger
import upickle.default.*

import scala.concurrent.ExecutionContext
import scala.util.Try

/** A saved floor: evacuationGrid's scenario string (`<sprite map>:<tiles>:<persons>`, evacuationGrid's "Scenario as String"), with real sprites
  * and their movement properties. Everything else is decoded from it; editors and playback work on the decoded evacuationGrid floor. */
case class EvacuationFloorPlan(scenario: String) derives ReadWriter {
  private val decoded = EvacuationFloorPlan.decodings.tryLoadingSync(scenario)(using ExecutionContext.global)
  require(decoded.isSuccess, "The scenario must be a valid evacuationGrid scenario in its canonical form: " + decoded.failed.map(_.getMessage).getOrElse(""))

  val spriteMap: EvaSpriteMap = decoded.get._1
  val floorMap: EvaFloorMap = decoded.get._2
  require(EvacuationFloorPlan.spriteMaps.contains(spriteMap.id), "The workbook supports the sprite maps " +
    EvacuationFloorPlan.spriteMaps.map(_.id).mkString(", "))

  def cols: Int = floorMap.floorMatrix.dim.cols

  def rows: Int = floorMap.floorMatrix.dim.rows

  def peopleCount: Int = floorMap.persons.size

  /** Cells people leave the floor through (evacuationGrid's save tiles). */
  def exitCount: Int = new FloorMatrix(floorMap.floorMatrix).savePositions.size
}

object EvacuationFloorPlan {
  /** The sprite maps answers are stored in, one per layout; editors draw them in any sprite map of the layout. */
  val spriteMaps: Seq[SpriteMapResourceIdentifier] = List("default16", "topdown32").flatMap(SpriteMapResourceIdentifier.getFrom)
  val defaultSpriteMap: SpriteMapResourceIdentifier = spriteMaps.head

  /** Decoding for the model only: the resource root is the client's concern. */
  private val modelRoot = "./"

  /** Each scenario's sprite map and floor, if it is written in evacuationGrid's canonical form (people in position order); editors
    * write a scenario per change, so [[of]] adds the scenarios it writes. */
  private val decodings = EvaDataCache[String, (EvaSpriteMap, EvaFloorMap)](ConsoleLogger("EvacuationFloorPlans"),
    SyncCacheFunction(scenario => {
      val (spriteMap, floorMap) = FloorMapIO.decodeScenario(scenario, modelRoot).get
      require(scenario == FloorMapIO(spriteMap).serialize(floorMap), "The scenario is not written in evacuationGrid's canonical form")
      (spriteMap, floorMap)
    }), capacity = Some(64))

  def of(spriteMap: EvaSpriteMap, floorMap: EvaFloorMap): EvacuationFloorPlan = {
    val scenario = FloorMapIO(spriteMap).serialize(floorMap)
    // Decoded again, so that people are numbered as when the scenario is read.
    decodings.informAboutResult(scenario, (spriteMap, FloorMapIO(spriteMap).deserialize(scenario)))
    EvacuationFloorPlan(scenario)
  }

  /** The same floor in a supported sprite map of the same layout (evacuationGrid's presets come in several sizes), if there is one. */
  def fromScenario(scenario: String): Try[EvacuationFloorPlan] = FloorMapIO.decodeScenario(scenario, modelRoot).flatMap((spriteMap, floor) =>
    Try(spriteMaps.find(_.layout == spriteMap.id.layout)
      .getOrElse(throw new IllegalArgumentException(s"The workbook does not support the sprite map ${spriteMap.id.id}")))
      .flatMap(EvaSpriteMaps.load(_, modelRoot)).flatMap(supported => Try(of(supported, floor))))

  /** A floor in the default sprite map without thin walls, row by row: `#` wall, `.` floor, `E` exit, `P` a person on
    * floor, `S` a person on an exit; [[drawn]] with no wall between the cells.
    */
  def sketched(rows: String*): EvacuationFloorPlan =
    drawn(("" +: rows.flatMap(row => List(row.flatMap(cell => s" $cell"), ""))) *)

  /** A floor in the default sprite map drawn as text with thin walls between cells, like a floor plan. Line `2y + 1`
    * holds row `y`: at `2x + 1` cell `x` as in [[sketched]], at `2x` a `|` for a wall on its left. Line `2y` holds the
    * grid line above row `y`: at `2x + 1` a `-` for a wall on top of cell `x`. Other characters (corners, `+`) are
    * ignored. A blank cell is floor, so that a drawing shows its walls and lines may end early; the longest line gives
    * the floor's width. No cell draws the floor's right and bottom border, so a wall there is rejected: a building needs
    * a column and a row outside it.
    *
    * A cell draws the walls on its top and left edge with the default sprite map's border tiles. A cell whose top-left
    * corner closes walls coming from above and from the left gets a corner tile, so that nobody slips through the
    * corner diagonally; at any other corner a border tile next to it already blocks the diagonal.
    */
  def drawn(lines: String*): EvacuationFloorPlan = {
    val sprites = EvaSpriteMaps.load(defaultSpriteMap, modelRoot).get

    def named[S](name: String): S = sprites.sprites.find(_.name == name).get.asInstanceOf[S]

    val cols = lines.map(_.length).maxOption.getOrElse(0) / 2
    val rows = lines.size / 2
    require(lines.size % 2 == 1 && rows > 0 && cols > 0, "A drawing has an odd number of lines, every second one a row of cells")

    def at(line: Int, column: Int): Char = lines(line).lift(column).getOrElse(' ')

    def cell(x: Int, y: Int): Char = at(2 * y + 1, 2 * x + 1)

    def wallOnTop(x: Int, y: Int): Boolean = x >= 0 && y >= 0 && at(2 * y, 2 * x + 1) == '-'

    def wallOnLeft(x: Int, y: Int): Boolean = x >= 0 && y >= 0 && at(2 * y + 1, 2 * x) == '|'

    require(!lines.last.contains('-') && (0 until rows).forall(y => at(2 * y + 1, 2 * cols) != '|'),
      "A wall on the floor's right or bottom border would not be drawn: leave a column and a row outside it")
    val positions = for (y <- 0 until rows; x <- 0 until cols) yield MatrixPosition(x, y)
    require(positions.forall(pos => " .#EPS".contains(cell(pos.x, pos.y))), "Cells are blank or one of # . E P S")
    def drawsWall(x: Int, y: Int): Boolean = wallOnTop(x, y) || wallOnLeft(x, y) || wallOnLeft(x, y - 1) && wallOnTop(x - 1, y)
    require(positions.forall(pos => !"ES".contains(cell(pos.x, pos.y)) || !drawsWall(pos.x, pos.y)),
      "An exit cannot draw a wall: none may run along its top or left edge or meet at its top left corner")

    def tile(x: Int, y: Int): FloorSprite = cell(x, y) match {
      case '#' => named("closed")
      case 'E' | 'S' => named("save_single")
      case _ => (wallOnTop(x, y), wallOnLeft(x, y)) match {
        case (true, true) => named("border_top_left")
        case (true, false) => named("border_top")
        case (false, true) => named("border_left")
        case (false, false) if wallOnLeft(x, y - 1) && wallOnTop(x - 1, y) => named("corner_top_left")
        case (false, false) => sprites.defaultEmpty
      }
    }

    val dim = MatrixDimension(cols, rows)
    val person = named[PersonSprite]("person_male")
    of(sprites, EvaFloorMap(Matrix(dim, positions.map(pos => tile(pos.x, pos.y)).toList),
      positions.filter(pos => "PS".contains(cell(pos.x, pos.y))).zipWithIndex.map((pos, id) => Person(id, pos.in(dim), person)).toSet))
  }

  def empty(cols: Int = 8, rows: Int = 6, spriteMap: SpriteMapResourceIdentifier = defaultSpriteMap): EvacuationFloorPlan = {
    val sprites = EvaSpriteMaps.load(spriteMap, modelRoot).get
    of(sprites, EvaFloorMap(Matrix(MatrixDimension(cols, rows), List.fill(cols * rows)(sprites.defaultEmpty)), Set.empty))
  }
}
