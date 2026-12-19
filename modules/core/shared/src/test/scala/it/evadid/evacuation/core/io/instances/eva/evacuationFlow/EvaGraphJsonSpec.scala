package it.evadid.evacuation.core.io.instances.eva.evacuationFlow

import it.evadid.evacuation.core.datastructures.graph.PositionableEdge
import it.evadid.core.datastructures.geometry.Point
import it.evadid.evacuation.core.graphic.model.{EvaImage, EvaFileInformation}
import it.evadid.evacuation.core.io.instances.eva.evacuationFlow.EvaGraphFlowJsonConverter.{GraphData, SimpleEdge}
import it.evadid.evacuation.evacuationFlow.model.evagraph.*
import it.evadid.core.util.io.CodecLaws.assertRoundTrips
import munit.FunSuite
import upickle.default.*

class EvaGraphJsonSpec extends FunSuite {
  private val a = Router.at(-3, 4, 2, 10, false)
  private val b = Router.at(9, 10, 0, 100, true)
  private val edge = SimpleEdge(a, b, ConnectionInfo(1, 250))

  test("graph transfer records have default codecs without importing converter givens") {
    assertRoundTrips(edge)
    assertRoundTrips(GraphData(List(a, b), List(edge)))
    assertRoundTrips(GraphData(Nil, Nil))
  }
  test("graph JSON round trips preserve nodes, isolated nodes, directions and edge metadata") {
    val isolated = Router.at(30, 40)
    val graph = EvaGraphModel(List(a, b, isolated), List(new PositionableEdge(a, b, edge.content), new PositionableEdge(b, a, ConnectionInfo(2, 500))))
    val encoded = EvaGraphFlowJsonConverter.encode(graph)
    val decoded = EvaGraphFlowJsonConverter.decode(encoded)
    assertEquals(decoded.nodesList, graph.nodesList)
    assertEquals(decoded.edgesList.map(e => (e.start, e.dest, e.content)), graph.edgesList.map(e => (e.start, e.dest, e.content)))
    assertEquals(ujson.read(EvaGraphFlowJsonConverter.encode(decoded)), ujson.read(encoded))
  }
  test("empty graphs round trip through the legacy JSON converter") {
    val decoded = EvaGraphFlowJsonConverter.decode("""{"nodes":[],"edges":[]}""")
    assertEquals(decoded.nodesList, Nil)
    assertEquals(decoded.edgesList, Nil)
  }
  test("graph JSON reads and writes nodes with their position, capacities and exit") {
    val json = """{"nodes":[{"pos":{"x":0,"y":0},"initCapacity":1,"maxCapacity":10,"isExit":false}],"edges":[]}"""
    val decoded = EvaGraphFlowJsonConverter.decode(json)
    assertEquals(decoded.nodesList, List(Router.at(0, 0, 1, 10, false)))
    assertEquals(ujson.read(EvaGraphFlowJsonConverter.encode(decoded)), ujson.read(json))
  }
  test("positionable edges and graph models have default codecs with restored graph behavior") {
    val positioned = new PositionableEdge(a, b, edge.content)
    assertRoundTrips(positioned)
    val graph = EvaGraphModel(List(a, b), List(positioned))
    assertRoundTrips(graph)
    val decoded = readBinary[EvaGraphModel](writeBinary(graph))
    assertEquals(decoded.dirEdgesBetween(a, b).toList, List(positioned))
    assertEquals(decoded.edgesList.head.pos, positioned.pos)
    assertEquals(decoded.getDistFromEdge(decoded.edgesList.head), 250.0)
  }

}
