package it.evadid.evacuation.evacuationGrid.io

import it.evadid.core.util.io.{Base64Text, Serializer}
import it.evadid.evacuation.core.datastructures.matrix.{Matrix, MatrixDimension, MatrixPosition}
import it.evadid.evacuation.core.graphic.spritemap.{EvaSpriteMap, EvaSpriteMaps, SpriteMapResourceIdentifier}
import it.evadid.evacuation.core.graphic.sprites.traits.{FloorSprite, PersonSprite}
import it.evadid.core.util.io.binary.{ByteCompression, ByteFields}
import it.evadid.evacuation.evacuationGrid.model.{EvaFloorMap, Person}

import scala.util.Try

/** evacuationGrid's scenario string `<sprite map>:<tiles>:<persons>`: the tiles as the floor's dimension and its sprites'
  * ids, the people as position and sprite id, each compressed with [[ByteCompression]] and written in Base64.
  */
case class FloorMapIO(spriteMap: EvaSpriteMap) extends Serializer[EvaFloorMap] {

  override def serialize(floorMap: EvaFloorMap): String = {
    val tiles = Base64Text.write(ByteCompression.convertToO(tileBytes(floorMap.floorMatrix)))
    val persons = Base64Text.write(ByteCompression.convertToO(personBytes(floorMap.persons)))
    spriteMap.id.layout + spriteMap.id.size + ":" + tiles + ":" + persons
  }

  override def deserialize(scenario: String): EvaFloorMap = {
    val parts = scenario.trim.split(":")
    require(parts.length == 3, "A scenario is formatted as spriteMap:tiles:persons, but has " + parts.length + " parts")
    val floorMatrix = tilesOf(ByteCompression.convertToI(Base64Text.read(parts(1))))
    // Earlier versions wrote "null" for no people.
    val persons = if ("null".equalsIgnoreCase(parts(2))) Set.empty[Person]
    else personsOf(ByteCompression.convertToI(Base64Text.read(parts(2))), floorMatrix.dim)
    EvaFloorMap(floorMatrix, persons)
  }

  private def tileBytes(tiles: Matrix[FloorSprite]): Array[Byte] =
    ByteFields.writeInt(tiles.dim.cols) ++ ByteFields.writeInt(tiles.dim.rows) ++ ByteFields.writeIndices(tiles.elements.map(_.id))

  private def tilesOf(bytes: Array[Byte]): Matrix[FloorSprite] = {
    val dim = MatrixDimension(ByteFields.readInt(bytes.slice(0, 4)), ByteFields.readInt(bytes.slice(4, 8)))
    val ids = ByteFields.readIndices(bytes.drop(8))
    val tiles = ids.flatMap(id => spriteMap.sprites.collectFirst { case tile: FloorSprite if tile.id == id => tile })
    require(tiles.size == ids.size, "A tile id names no floor sprite")
    require(tiles.size == dim.cols * dim.rows, "The tiles do not fill the floor")
    Matrix(dim, tiles.toList)
  }

  // Ordered by position, so that equal floors always encode to the same scenario string.
  private def personBytes(persons: Set[Person]): Array[Byte] =
    persons.toList.sortBy(person => (person.pos.cPos.y, person.pos.cPos.x)).toArray.flatMap(person =>
      ByteFields.writeInt(person.pos.cPos.x) ++ ByteFields.writeInt(person.pos.cPos.y) ++ ByteFields.writeInt(person.sprite.id))

  // Broken people are refused like broken tiles: a length that is no multiple of a person and an unknown sprite both
  // throw, as Serializer decoders do; callers wrap decoding in Try or the scenario cache.
  private def personsOf(bytes: Array[Byte], dim: MatrixDimension): Set[Person] = {
    require(bytes.length % FloorMapIO.bytesPerPerson == 0, s"A person has ${FloorMapIO.bytesPerPerson} bytes")
    bytes.grouped(FloorMapIO.bytesPerPerson).zipWithIndex.map((person, index) => {
      val id = ByteFields.readInt(person.slice(8, 12))
      val sprite = spriteMap.sprites.collectFirst { case sprite: PersonSprite if sprite.id == id => sprite }
        .getOrElse(throw new IllegalArgumentException("Cannot find person sprite with id " + id))
      Person(index, MatrixPosition(ByteFields.readInt(person.slice(0, 4)), ByteFields.readInt(person.slice(4, 8))).in(dim), sprite)
    }).toSet
  }

}

object FloorMapIO {

  private val bytesPerPerson = 12

  /** The sprite map named by a scenario string's prefix (e.g. `topdown32` in `topdown32:<tiles>:<persons>`). */
  def spriteMapOf(scenario: String, resourceRoot: String): Try[EvaSpriteMap] = Try {
    val parts = scenario.trim.split(":")
    require(parts.length == 3, "A scenario must be formatted as spriteMap:tiles:persons, but has " + parts.length + " parts")
    SpriteMapResourceIdentifier.getFrom(parts(0)).getOrElse(throw new IllegalArgumentException("Unknown sprite map '" + parts(0) + "'"))
  }.flatMap(EvaSpriteMaps.load(_, resourceRoot))

  /** A scenario string's sprite map and floor. */
  def decodeScenario(scenario: String, resourceRoot: String): Try[(EvaSpriteMap, EvaFloorMap)] =
    spriteMapOf(scenario, resourceRoot).flatMap(spriteMap => Try(spriteMap -> FloorMapIO(spriteMap).deserialize(scenario)))

}
