package it.evadid.workbook.interactions.evacuation

import it.evadid.core.datastructures.geometry.Point
import it.evadid.evacuation.evacuationFlow.algorithm.routing.EvacuationFlowSimulation
import it.evadid.evacuation.evacuationFlow.algorithm.strategy.ClosestGoalStrategy
import it.evadid.evacuation.evacuationFlow.model.evagraph.{ConnectionInfo, EvaGraphModel, Router}
import it.evadid.evacuation.evacuationFlow.algorithm.strategy.EvacuationFlowStrategy
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest}
import it.evadid.evacuation.core.io.instances.eva.evacuationFlow.{EvaFlowGraphBase64Converter, EvaGraphFlowJsonConverter}
import munit.FunSuite

import it.evadid.workbook.abstractions.{ElementId, ExecutionContextInformation}

import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.Future

class EvacuationFlowInteractionSpec extends FunSuite {

  test("every preset is a valid scenario whose people all reach an exit") {
    EvacuationFlowInteraction.presets.foreach { (key, scenario) =>
      val graph = scenario.graph
      assert(EvacuationFlowInteraction.isValid(scenario), key)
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

  test("scenarios outside their area, with unknown routers or an unsupported background are rejected") {
    val inside = Router.at(100, 100)
    val interaction = EvacuationFlowInteraction(ElementId("graph"))

    def scenario(graph: EvaGraphModel) = EvacuationFlowScenario(graph)

    intercept[IllegalArgumentException](interaction.validateState(scenario(EvaGraphModel(List(Router.at(-1, 100)), Nil))))
    intercept[IllegalArgumentException](interaction.validateState(scenario(EvaGraphModel(List(Router.at(100, 100, 100)), Nil))))
    intercept[IllegalArgumentException](interaction.validateState(scenario(EvaGraphModel(List(inside), EvaGraphModel.emptyGraph().+=(inside, Router.at(200, 100), 1).edgesList))))
    intercept[IllegalArgumentException](interaction.validateState(EvacuationFlowScenario(EvaGraphModel(List(Router.at(500, 100)), Nil), width = 400)))
    intercept[IllegalArgumentException](interaction.validateState(EvacuationFlowScenario(EvaGraphModel.emptyGraph(), width = 100)))
    intercept[IllegalArgumentException](interaction.validateState(EvacuationFlowScenario(EvaGraphModel.emptyGraph(),
      background = Some(EvacuationFlowBackground("https://example.org/plan.png")))))
    intercept[IllegalArgumentException](interaction.validateState(EvacuationFlowScenario(EvaGraphModel.emptyGraph(),
      background = Some(EvacuationFlowBackground("data:image/png;base64,AAAA", alpha = 256)))))
    interaction.validateState(EvacuationFlowScenario(EvaGraphModel.emptyGraph(), 1600, 1200,
      Some(EvacuationFlowBackground("data:image/png;base64,AAAA"))))
  }

  test("each strategy is its own annotation: a result answers requests for its strategy only") {
    val scenario = EvacuationFlowInteraction.sportsHall
    val format = AnnotationFormat.EvacuationFlowResultFormat
    Future.sequence(EvacuationFlowStrategy.values.toList.map(strategy => EvacuationFlowAnnotator()
      .annotate(scenario, AnnotationRequest.SimulateFlow(strategy), ExecutionContextInformation.default, _ => ()).result)).map { results =>
      assertEquals(results.map(_.strategy), EvacuationFlowStrategy.values.toList)
      results.foreach { result =>
        assertEquals(result.people, scenario.graph.peopleCount)
        assert(result.everyoneEvacuated, result.strategy.toString)
        assertEquals(result.arrivalsInMs.max, result.durationInMs)
        assert(result.movementEvents >= result.people, result.strategy.toString)
        EvacuationFlowStrategy.values.foreach(asked => assertEquals(
          format.answers(scenario, result, AnnotationRequest.SimulateFlow(asked)), asked == result.strategy))
      }
      assert(format.answers(scenario, results.head, AnnotationRequest.OfAnswer))
      assert(!format.sameRequest(results(0), results(1)))
      assertEquals(format.empty(scenario, AnnotationRequest.SimulateFlow(EvacuationFlowStrategy.MultipleGoal50)),
        EvacuationFlowResult(EvacuationFlowStrategy.MultipleGoal50, 0, scenario.graph.peopleCount, 0, Nil))
      assertEquals(upickle.default.read[EvacuationFlowResult](upickle.default.write(results(2))), results(2))
    }
  }

  test("a stored scenario reads back from JSON and from Base64; other text does not") {
    val graph = EvacuationFlowInteraction.sportsHall.graph
    assertEquals(EvacuationFlowInteraction.readGraph(EvaGraphFlowJsonConverter.encode(graph)), Right(graph))
    assertEquals(EvacuationFlowInteraction.readGraph(" " + EvaFlowGraphBase64Converter.encode(graph) + "\n").map(_.nodesList), Right(graph.nodesList))
    assert(EvacuationFlowInteraction.readGraph("no scenario").isLeft)
  }

  test("a result counts the people that reached an exit by a time") {
    val result = EvacuationFlowResult(EvacuationFlowStrategy.ClosestGoal, 900, 3, 4, List(100, 400, 900))
    assertEquals(List(0L, 100L, 899L, 900L).map(result.evacuatedAt), List(0, 1, 2, 3))
  }

}
