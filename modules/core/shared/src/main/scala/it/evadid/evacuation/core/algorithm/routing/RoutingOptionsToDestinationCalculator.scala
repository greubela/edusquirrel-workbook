package it.evadid.evacuation.core.algorithm.routing

import it.evadid.evacuation.core.algorithm.routing.model.RoutingOption
import it.evadid.evacuation.core.datastructures.graph.{Edge, WeightedNeighbourStructure}
import it.evadid.evacuation.core.datastructures.maps.MultiHashMapList

import scala.collection.mutable

class RoutingOptionsToDestinationCalculator {

  def routingOptionsMap[N, I, E <: Edge[N, I]](graph: WeightedNeighbourStructure[N, I, E], destination: N): MultiHashMapList[N, RoutingOption[N]] = {
    executeDijkstra(graph, destination) //.getCopyWithApplied(op => RoutingOption(op.path.reverse, op.remainingDistance))
  }

  // must be bidirectional
  private def executeDijkstra[N, I, E <: Edge[N, I]](graph: WeightedNeighbourStructure[N, I, E], startPoint: N): MultiHashMapList[N, RoutingOption[N]] = {

    val paths: MultiHashMapList[N, RoutingOption[N]] = new MultiHashMapList[N, RoutingOption[N]]()

    val closedEdges = mutable.HashSet[Edge[N, I]]()

    val distOrdering: Ordering[RoutingOption[N]] = Ordering.by(_.remainingDistance)
    val queue = new mutable.PriorityQueue[RoutingOption[N]]()(using distOrdering.reverse)

    queue += RoutingOption[N](startPoint, None, startPoint, 0)

    while (queue.nonEmpty) {
      val toClose = queue.dequeue()
      val closedNode = toClose.curPos
      paths.addElement((closedNode, toClose))

      //println("toClose: " + toClose)
      //println("----  queue (before): " + queue)

      val neighbours = graph.getNeighbours(closedNode)
      //println("#### neighbours: " + neighbours)
      neighbours.foreach(curNeighbour => {
        //println("    neighbour: " + curNeighbour)
        // Do not extend if: a) edge would create a cycle b) edge was already closed. last one ignored
        if (!closedEdges.contains(curNeighbour)) { //} && !toClose.path.contains(curNeighbour.dest)) {
          closedEdges += curNeighbour

          val dist = graph.getDistFromEdge(curNeighbour)
          val newOption = RoutingOption(curNeighbour.dest, Some(curNeighbour.start), startPoint, toClose.remainingDistance + dist)
          queue += newOption
        }
      })

      //  println("----  queue  (after): " + queue + "\n")
    }

    paths
  }

}
