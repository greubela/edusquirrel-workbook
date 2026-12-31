package it.evadid.evacuation.evacuationFlow.algorithm.routing

import it.evadid.evacuation.core.algorithm.routing.RoutingOptionsToDestinationCalculator
import it.evadid.evacuation.core.algorithm.routing.model.RoutingOption
import it.evadid.evacuation.core.datastructures.graph.{PositionableEdge, WeightedNeighbourStructure}
import it.evadid.evacuation.core.datastructures.maps.MultiHashMapList
import it.evadid.evacuation.evacuationFlow.algorithm.events.eventtypes.{PersonFinishedEvent, PersonInsertedEvent, PersonReceivedEvent, PersonSentEvent}
import it.evadid.evacuation.evacuationFlow.algorithm.events.traits.PersonEvent
import it.evadid.evacuation.evacuationFlow.algorithm.routing.FlowRoutingMap.FlowRoutingMap
import it.evadid.evacuation.evacuationFlow.algorithm.strategy.ClosestGoalStrategy
import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaGraphTypes.EvaGraph
import it.evadid.evacuation.evacuationFlow.model.evagraph.{ConnectionInfo, EvaGraphModel, EvaPerson, Router}
import scala.annotation.tailrec


class EvacuationFlowSimulation(states: List[EvacuationState]) {
  require(states.nonEmpty, "An evacuation simulation must contain its initial state")
  require(states.zip(states.drop(1)).forall((before, after) => before.currenTimestamp <= after.currenTimestamp),
    "Evacuation states must be ordered by timestamp")

  def getStates(): List[EvacuationState] = states

  def getStateAt(timeInMs: Long): EvacuationState =
    states.tail.iterator.takeWhile(_.currenTimestamp <= timeInMs).foldLeft(states.head)((_, state) => state)

  /** When the last person arrives at an exit, or the simulation stops because nobody can move any more. */
  def durationInMs: Long = states.last.currenTimestamp

  /** How many people have reached an exit by `timeInMs`. */
  def evacuatedAt(timeInMs: Long): Int = getStateAt(timeInMs).handledEvents.count(_.isInstanceOf[PersonFinishedEvent])

  /** Where the people are over the run: first where they wait before anyone sets off, then after all that happened at
    * each later moment, in order. Who reaches an exit stays counted there.
    */
  def occupancy: Vector[EvacuationFlowSimulation.Occupancy] = {
    val (inserted, moves) = states.last.handledEvents.partition(_.isInstanceOf[PersonInsertedEvent])
    val start = inserted.foldLeft(EvacuationFlowSimulation.Occupancy(0, Map.empty, 0))(_.after(_))
    val (earlier, last) = moves.foldLeft((Vector.empty[EvacuationFlowSimulation.Occupancy], start)) { case ((done, current), event) =>
      if done.nonEmpty && current.timeInMs == event.eventStartTimestamp then (done, current.after(event))
      else (done :+ current, current.after(event))
    }
    earlier :+ last
  }
}


object EvacuationFlowSimulation {

  /** How many people are at each router ([[at]]) and how many are on their way along a connection at `timeInMs`. */
  case class Occupancy(timeInMs: Long, atRouter: Map[Router, Int], onTheWay: Int) {
    def at(router: Router): Int = atRouter.getOrElse(router, 0)

    private def moved(router: Router, by: Int): Map[Router, Int] = atRouter.updated(router, at(router) + by)

    /** After `event`; reaching an exit changes nothing, as who arrives there stays. */
    def after(event: PersonEvent): Occupancy = event match {
      case inserted: PersonInsertedEvent => Occupancy(inserted.eventStartTimestamp, moved(inserted.router, 1), onTheWay)
      case sent: PersonSentEvent => Occupancy(sent.eventStartTimestamp, moved(sent.edge.start, -1), onTheWay + 1)
      case received: PersonReceivedEvent => Occupancy(received.eventStartTimestamp, moved(received.edge.dest, 1), onTheWay - 1)
      case other => copy(timeInMs = other.eventStartTimestamp)
    }
  }


  def simulateEvacuation(graph: EvaGraph, flowStrategy: FlowStrategy): EvacuationFlowSimulation =
    new EvacuationFlowSimulation(collectStates(getInitialState(graph), flowStrategy))

  // Keep the existing bound, including its final recorded state, without computing an unused successor.
  private val MaxStates = 10000

  private def collectStates(initial: EvacuationState, strategy: FlowStrategy): List[EvacuationState] = {
    @tailrec
    def collect(current: EvacuationState, remaining: Int, previous: List[EvacuationState]): List[EvacuationState] =
      if remaining == 1 then (current :: previous).reverse
      else current.calculateNextState(strategy) match {
        case Some(next) => collect(next, remaining - 1, current :: previous)
        case None => (current :: previous).reverse
      }

    collect(initial, MaxStates, Nil)
  }

  def getInitialState(graph: EvaGraph): EvacuationState = {
    val initialState = PositionStateMap.getEmpty(graph)
    val routingsMap: FlowRoutingMap = getRoutingOptionsMap(graph)

    val insertionEvents = getInitialEvents(graph)
    val state = EvacuationState(initialState, insertionEvents.map(_.person).toSet, routingsMap, 0, List(), insertionEvents.map(event => event: PersonEvent))
    state
  }


  private def getRoutingOptionsMap(graph: EvaGraph): MultiHashMapList[Router, RoutingOption[Router]] = {

    val resultMap: MultiHashMapList[Router, RoutingOption[Router]] = new MultiHashMapList[Router, RoutingOption[Router]]()
    val calculator = new RoutingOptionsToDestinationCalculator()

    val savePositions = graph.nodes.filter(_.isExit)


    val wgs: WeightedNeighbourStructure[Router, ConnectionInfo, PositionableEdge[Router, ConnectionInfo]] = graph

    savePositions.map(obj => calculator.routingOptionsMap(wgs, obj)).foreach(resultMap.addAll)

    resultMap
  }

  private def getInitialEvents(graph: EvaGraph): Set[PersonInsertedEvent] =
    graph.nodes.toList.flatMap(node => List.fill(node.initCapacity)(node)).zipWithIndex.map { (node, index) =>
      PersonInsertedEvent(EvaPerson(index, Nil), node, graph, 0, -1)
    }.toSet

}
