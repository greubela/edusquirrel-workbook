package it.evadid.evacuation.evacuationFlow.io

import it.evadid.evacuation.core.datastructures.graph.PositionableEdge
import it.evadid.evacuation.evacuationFlow.model.evagraph.*
import it.evadid.core.util.io.CodecLaws.assertRoundTrips
import munit.FunSuite
import upickle.default.*

class EvaFlowGraphTextSpec extends FunSuite {
  private val a = Router.at(-3, 4, 2, 10, false)
  private val b = Router.at(9, 10, 0, 100, true)
  private val isolated = Router.at(30, 40)
  private val graph = EvaGraphModel(List(a, b, isolated),
    List(new PositionableEdge(a, b, ConnectionInfo(1, 250)), new PositionableEdge(b, a, ConnectionInfo(2, 500))))

  private def connections(graph: EvaGraphModel) = graph.edgesList.map(e => (e.start, e.dest, e.content))

  test("both texts keep routers, isolated routers, directions and connection metadata") {
    for (format <- List(EvaFlowGraphText.json, EvaFlowGraphText.base64)) {
      val decoded = format.deserialize(format.serialize(graph))
      assertEquals(decoded.nodesList, graph.nodesList)
      assertEquals(connections(decoded), connections(graph))
      assertEquals(format.serialize(decoded), format.serialize(graph))
    }
  }
  test("the JSON names routers by position, capacities and exit, and connections by start, dest and content") {
    val json = """{"nodes":[{"pos":{"x":0,"y":0},"initCapacity":1,"maxCapacity":10,"isExit":false},""" +
      """{"pos":{"x":5,"y":0},"initCapacity":0,"maxCapacity":10,"isExit":true}],"edges":[{"start":{"pos":{"x":0,"y":0},""" +
      """"initCapacity":1,"maxCapacity":10,"isExit":false},"dest":{"pos":{"x":5,"y":0},"initCapacity":0,"maxCapacity":10,""" +
      """"isExit":true},"content":{"maxParallelism":2,"delayInMs":300}}]}"""
    val decoded = EvaFlowGraphText.json.deserialize(json)
    assertEquals(decoded.nodesList, List(Router.at(0, 0, 1, 10, false), Router.at(5, 0, 0, 10, true)))
    assertEquals(connections(decoded), List((decoded.nodesList.head, decoded.nodesList(1), ConnectionInfo(2, 300))))
    assertEquals(ujson.read(EvaFlowGraphText.json.serialize(decoded)), ujson.read(json))
    assertEquals(EvaFlowGraphText.json.deserialize("""{"nodes":[],"edges":[]}""").nodesList, Nil)
  }
  test("the Base64 layout stores whole pixels and rejects connections to missing routers") {
    val rounded = EvaFlowGraphText.base64.deserialize(EvaFlowGraphText.base64.serialize(EvaGraphModel(List(Router.at(1.4, 2.6)), Nil)))
    assertEquals(rounded.nodesList, List(Router.at(1, 3)))
    val stranger = new PositionableEdge(a, Router.at(99, 99), ConnectionInfo(1, 1))
    assert(EvaFlowGraphText.base64.trySerialize(EvaGraphModel(List(a), List(stranger))).isLeft)
    assert(EvaFlowGraphText.base64.tryDeserialize("not base64!").isLeft)
  }
  test("positionable edges and graph models have default codecs with restored graph behavior") {
    val positioned = new PositionableEdge(a, b, ConnectionInfo(1, 250))
    assertRoundTrips(positioned)
    val model = EvaGraphModel(List(a, b), List(positioned))
    assertRoundTrips(model)
    val decoded = readBinary[EvaGraphModel](writeBinary(model))
    assertEquals(decoded.dirEdgesBetween(a, b).toList, List(positioned))
    assertEquals(decoded.edgesList.head.pos, positioned.pos)
    assertEquals(decoded.getDistFromEdge(decoded.edgesList.head), 250.0)
  }
}
