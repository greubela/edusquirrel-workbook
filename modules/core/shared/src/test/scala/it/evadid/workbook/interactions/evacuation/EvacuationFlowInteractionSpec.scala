package it.evadid.workbook.interactions.evacuation

import it.evadid.core.datastructures.geometry.Point
import it.evadid.evacuation.evacuationFlow.algorithm.routing.EvacuationFlowSimulation
import it.evadid.evacuation.evacuationFlow.algorithm.strategy.ClosestGoalStrategy
import it.evadid.evacuation.evacuationFlow.model.evagraph.{ConnectionInfo, EvaGraphModel, Router}
import munit.FunSuite

class EvacuationFlowInteractionSpec extends FunSuite {

  test("every preset is a valid scenario whose people all reach an exit") {
    EvacuationFlowInteraction.presets.foreach { (key, graph) =>
      assert(EvacuationFlowInteraction.isValid(graph), key)
      assert(graph.peopleCount > 0 && graph.exitCount > 0, key)
      val simulation = EvacuationFlowSimulation.simulateEvacuation(graph, ClosestGoalStrategy)
      assert(simulation.durationInMs > 0, key)
      assertEquals(simulation.evacuatedAt(0), 0, key)
      assertEquals(simulation.evacuatedAt(simulation.durationInMs), graph.peopleCount, key)
    }
  }

  test("people without a way out stay, and the simulation ends") {
    val room = Router.at(100, 100, 3)
    val graph = EvaGraphModel.emptyGraph().+=(room, Router.at(200, 100), 1)
    val simulation = EvacuationFlowSimulation.simulateEvacuation(graph, ClosestGoalStrategy)
    assertEquals(simulation.evacuatedAt(simulation.durationInMs), 0)
  }

  test("editing replaces connections in both directions and finds them near their line") {
    val a = Router.at(100, 100, 2)
    val b = Router.at(300, 100, isExit = true)
    val graph = EvaGraphModel.emptyGraph().+=(a, b, 1).withConnection(b, a, ConnectionInfo(3, 800))
    assertEquals(graph.edgesList.map(edge => (edge.start, edge.dest, edge.content)).toSet,
      Set((b, a, ConnectionInfo(3, 800)), (a, b, ConnectionInfo(3, 800))))
    assertEquals(graph.connectionNear(Point(200.0, 106.0), 8).map(edge => Set(edge.start, edge.dest)), Some(Set(a, b)))
    assertEquals(graph.connectionNear(Point(200.0, 120.0), 8), None)
    assertEquals(graph.connectionNear(Point(320.0, 100.0), 8), None)
    assertEquals(graph.deleteNodeAndEdges(b).edgesList, Nil)
  }

  test("scenarios outside the drawing area or with unknown routers are rejected") {
    val inside = Router.at(100, 100)
    val interaction = EvacuationFlowInteraction("graph")
    intercept[IllegalArgumentException](interaction.validateState(EvaGraphModel(List(Router.at(-1, 100)), Nil)))
    intercept[IllegalArgumentException](interaction.validateState(EvaGraphModel(List(Router.at(100, 100, 100)), Nil)))
    intercept[IllegalArgumentException](interaction.validateState(EvaGraphModel(List(inside), EvaGraphModel.emptyGraph().+=(inside, Router.at(200, 100), 1).edgesList)))
    interaction.validateState(EvaGraphModel.emptyGraph())
  }

}
