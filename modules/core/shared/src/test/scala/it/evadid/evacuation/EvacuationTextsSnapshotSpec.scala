package it.evadid.evacuation

import it.evadid.core.util.io.{Snapshots, TestFiles}
import it.evadid.core.util.io.binary.ByteCompression
import it.evadid.evacuation.evacuationFlow.io.EvaFlowGraphText
import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaGraphModel
import it.evadid.evacuation.evacuationGrid.io.FloorMapIO
import it.evadid.evacuation.evacuationGrid.model.DefaultFloors
import munit.FunSuite

import scala.util.Random

/** Scenario strings, compressed bytes and flow graphs as the evacuation io wrote them before it moved onto core's
  * converters: saved floors must still be read and written to the same text (floor plans require their canonical
  * form), exported graphs must still be read. Rewrite with `UPDATE_PERSISTED_SNAPSHOTS=1` only for an intended change.
  */
class EvacuationTextsSnapshotSpec extends FunSuite {
  private val path = "modules/core/shared/src/test/resources/persisted-records/evacuation-scenarios.txt"

  private val floors = List("default" -> DefaultFloors.default, "dfSportsHall40" -> DefaultFloors.dfSportsHall40,
    "dfSportsHall120" -> DefaultFloors.dfSportsHall120, "dfCSTop" -> DefaultFloors.dfCSTop, "dfCSBot" -> DefaultFloors.dfCSBot,
    "dfDataCenterEmpty" -> DefaultFloors.dfDataCenterEmpty, "tdEmpty" -> DefaultFloors.tdEmpty, "tdSportsHall40" -> DefaultFloors.tdSportsHall40)
  private val samples = {
    val random = new Random(7)
    List(Array.emptyByteArray, Array[Byte](0), Array[Byte](1, 1, 1, 1), Array[Byte](0, 1, 0, 1, 0, 1, 0, 1), Array.fill[Byte](40)(3),
      (0 until 256).map(_.toByte).toArray, Array.tabulate[Byte](64)(i => (i % 4).toByte), Array.tabulate[Byte](96)(i => (i % 12).toByte),
      Array.tabulate[Byte](48)(i => (i % 8).toByte), Array.tabulate[Byte](24)(i => (i % 2).toByte), Array.fill[Byte](600)(-42),
      Array.fill[Byte](50)(random.nextInt(3).toByte), Array.fill[Byte](30)(random.nextInt().toByte))
  }
  private val flows = List("sportsHall" -> EvaGraphModel.createSportsHall(), "corridor" -> EvaGraphModel.createQuickTest())

  private def hex(bytes: Array[Byte]): String = bytes.map(b => f"$b%02x").mkString

  private def reencoded(scenario: String): String =
    FloorMapIO.decodeScenario(scenario, "./").map((spriteMap, floor) => FloorMapIO(spriteMap).serialize(floor)).get

  test("floors, compressed bytes and flow graphs are written as before") {
    val written =
      floors.map((name, scenario) => s"floor $name: " + reencoded(scenario)) ++
        samples.map(bytes => s"compressed ${hex(bytes)}: " + hex(ByteCompression.convertToO(bytes))) ++
        flows.flatMap((name, graph) => List(s"flow $name base64: " + EvaFlowGraphText.base64.serialize(graph),
          s"flow $name json: " + EvaFlowGraphText.json.serialize(graph)))
    assert(Snapshots.matches(path, written.mkString("", "\n", "\n")), "the evacuation texts changed; see the spec's comment")
  }
  test("saved texts are read back to what they were written from") {
    val saved = TestFiles.read(path).linesIterator.map(_.split(": ", 2)).map(parts => parts(0) -> parts(1)).toMap
    floors.foreach((name, _) => assertEquals(reencoded(saved(s"floor $name")), saved(s"floor $name"), name))
    samples.foreach(bytes => assertEquals(ByteCompression.convertToI(saved(s"compressed ${hex(bytes)}").grouped(2)
      .map(Integer.parseInt(_, 16).toByte).toArray).toList, bytes.toList))
    for ((name, graph) <- flows; format <- List("base64" -> EvaFlowGraphText.base64, "json" -> EvaFlowGraphText.json)) {
      val read = format._2.deserialize(saved(s"flow $name ${format._1}"))
      assertEquals(read.nodesList, graph.nodesList, s"$name ${format._1}")
      assertEquals(read.edgesList.map(e => (e.start, e.dest, e.content)), graph.edgesList.map(e => (e.start, e.dest, e.content)))
    }
  }
}
