package it.evadid.evacuation.evacuationGrid.io

import it.evadid.evacuation.core.graphic.spritemap.{EvaSpriteMap, EvaSpriteMaps, SpriteMapResourceIdentifier}
import it.evadid.evacuation.core.io.instances.binary.MinimalEncoder
import it.evadid.evacuation.core.io.instances.eva.SimpleFloorMatrixIdStringConverter
import it.evadid.evacuation.core.io.traits.encoder.IO
import it.evadid.evacuation.evacuationGrid.model
import it.evadid.evacuation.evacuationGrid.model.{EvaFloorMap, Person}

import java.util.Base64
import scala.collection.immutable.HashSet
import scala.util.Try

case class FloorMapIO(spriteMap: EvaSpriteMap) extends IO[EvaFloorMap, String] {

  override def encode(floorMap: EvaFloorMap): String = {

    val floorMatrixBytes = SimpleFloorMatrixIdStringConverter(spriteMap).encode(floorMap.floorMatrix)
    val personBytes = SimplePersonListEncoder(spriteMap, floorMap.floorMatrix.dim).encode(floorMap.persons)

    val floorMatCompressed = new MinimalEncoder().convert(floorMatrixBytes)
    val personsCompressed = new MinimalEncoder().convert(personBytes)

    val floorMatrixString = Base64.getEncoder.encodeToString(floorMatCompressed)
    val personString = if (personsCompressed.length > 0) Base64.getEncoder.encodeToString(personsCompressed) else "null"

    val res = spriteMap.id.layout + spriteMap.id.size + ":" + floorMatrixString + ":" + personString
    res
  }

  override def decode(out: String): EvaFloorMap = {

    val parts = out.trim().split(":")

    assert(parts.length == 3, "String '" + out + "' is not formatted correctly, should be spriteMap:tiles:persons (but has " + parts.length + " parts)")
    //assert("default".equalsIgnoreCase(parts(0)), "Must be default spritemap!")

    val floorMatrixBytesCompressed = Base64.getDecoder.decode(parts(1))
    val floorMatrixBytes: Array[Byte] = new MinimalEncoder().reconstruct(floorMatrixBytesCompressed)

    val floorMatrix = SimpleFloorMatrixIdStringConverter(spriteMap).decode(floorMatrixBytes)
    val persons =
      if ("null".equalsIgnoreCase(parts(2))) {
        HashSet[Person]()
      } else {
        val personsBytesCompressed = Base64.getDecoder.decode(parts(2))
        val personBytes: Array[Byte] = new MinimalEncoder().reconstruct(personsBytesCompressed)
        SimplePersonListEncoder(spriteMap, floorMatrix.dim).decode(personBytes)
      }
    model.EvaFloorMap(floorMatrix, persons)
  }


}

object FloorMapIO {

  /** The sprite map named by a scenario string's prefix (e.g. `topdown32` in `topdown32:<tiles>:<persons>`). */
  def spriteMapOf(scenario: String, resourceRoot: String): Try[EvaSpriteMap] = Try {
    val parts = scenario.trim.split(":")
    require(parts.length == 3, "A scenario must be formatted as spriteMap:tiles:persons, but has " + parts.length + " parts")
    SpriteMapResourceIdentifier.getFrom(parts(0)).getOrElse(throw new IllegalArgumentException("Unknown sprite map '" + parts(0) + "'"))
  }.flatMap(EvaSpriteMaps.load(_, resourceRoot))

  /** A scenario string's sprite map and floor. */
  def decodeScenario(scenario: String, resourceRoot: String): Try[(EvaSpriteMap, EvaFloorMap)] =
    spriteMapOf(scenario, resourceRoot).flatMap(spriteMap => Try(spriteMap -> FloorMapIO(spriteMap).decode(scenario)))

}
