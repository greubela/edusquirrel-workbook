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
  require(cols <= EvacuationFloorPlan.maxDimension && rows <= EvacuationFloorPlan.maxDimension,
    s"Floor dimensions must be at most ${EvacuationFloorPlan.maxDimension}")

  def cols: Int = floorMap.floorMatrix.dim.cols

  def rows: Int = floorMap.floorMatrix.dim.rows

  def peopleCount: Int = floorMap.persons.size

  /** Cells people leave the floor through (evacuationGrid's save tiles). */
  def exitCount: Int = new FloorMatrix(floorMap.floorMatrix).savePositions.size
}

object EvacuationFloorPlan {
  val maxDimension = 64

  /** The sprite maps whose images the workbook ships (`resources/workbookresources/evacuation/evacuationGrid/img/tiles`). */
  val spriteMaps: Seq[SpriteMapResourceIdentifier] = List("default16", "topdown32").flatMap(SpriteMapResourceIdentifier.getFrom)
  val defaultSpriteMap: SpriteMapResourceIdentifier = spriteMaps.head

  /** Decoding for the model only: the resource root is the client's concern. */
  private val modelRoot = "./"

  /** Each scenario's sprite map and floor, if it is written in evacuationGrid's canonical form (people in position order); editors
    * write a scenario per change, so [[of]] adds the scenarios it writes. */
  private val decodings = EvaDataCache[String, (EvaSpriteMap, EvaFloorMap)](ConsoleLogger("EvacuationFloorPlans"),
    SyncCacheFunction(scenario => {
      val (spriteMap, floorMap) = FloorMapIO.decodeScenario(scenario, modelRoot).get
      require(scenario == FloorMapIO(spriteMap).encode(floorMap), "The scenario is not written in evacuationGrid's canonical form")
      (spriteMap, floorMap)
    }), capacity = Some(64))

  def of(spriteMap: EvaSpriteMap, floorMap: EvaFloorMap): EvacuationFloorPlan = {
    val scenario = FloorMapIO(spriteMap).encode(floorMap)
    // Decoded again, so that people are numbered as when the scenario is read.
    decodings.informAboutResult(scenario, (spriteMap, FloorMapIO(spriteMap).decode(scenario)))
    EvacuationFloorPlan(scenario)
  }

  /** The same floor in a supported sprite map of the same layout (evacuationGrid's presets come in several sizes), if there is one. */
  def fromScenario(scenario: String): Try[EvacuationFloorPlan] = FloorMapIO.decodeScenario(scenario, modelRoot).flatMap((spriteMap, floor) =>
    Try(spriteMaps.find(_.layout == spriteMap.id.layout)
      .getOrElse(throw new IllegalArgumentException(s"The workbook does not support the sprite map ${spriteMap.id.id}")))
      .flatMap(EvaSpriteMaps.load(_, modelRoot)).flatMap(supported => Try(of(supported, floor))))

  /** A floor in the default sprite map, drawn row by row: `#` wall, `.` floor, `E` exit, `P` a person on floor, `S` a person on an exit. */
  def sketched(rows: String*): EvacuationFloorPlan = {
    val sprites = EvaSpriteMaps.load(defaultSpriteMap, modelRoot).get

    def named[S](name: String): S = sprites.sprites.find(_.name == name).get.asInstanceOf[S]

    val tiles = Map('#' -> named[FloorSprite]("closed"), '.' -> sprites.defaultEmpty, 'E' -> named[FloorSprite]("save_single"),
      'P' -> sprites.defaultEmpty, 'S' -> named[FloorSprite]("save_single"))
    require(rows.nonEmpty && rows.forall(row => row.length == rows.head.length && row.forall(tiles.contains)),
      "A sketch has rows of equal length made of # . E P S")
    val dim = MatrixDimension(rows.head.length, rows.size)
    val cells = for ((row, y) <- rows.zipWithIndex; (cell, x) <- row.zipWithIndex) yield (MatrixPosition(x, y), cell)
    val person = named[PersonSprite]("person_male")
    of(sprites, EvaFloorMap(Matrix(dim, cells.map((_, cell) => tiles(cell))),
      cells.filter((_, cell) => cell == 'P' || cell == 'S').zipWithIndex.map { case ((pos, _), id) => Person(id, pos.in(dim), person) }.toSet))
  }

  def empty(cols: Int = 8, rows: Int = 6, spriteMap: SpriteMapResourceIdentifier = defaultSpriteMap): EvacuationFloorPlan = {
    val sprites = EvaSpriteMaps.load(spriteMap, modelRoot).get
    of(sprites, EvaFloorMap(Matrix(MatrixDimension(cols, rows), List.fill(cols * rows)(sprites.defaultEmpty)), Set.empty))
  }
}
