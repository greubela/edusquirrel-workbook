package it.evadid.evacuation.evacuationGrid.algorithm.escaping

import it.evadid.evacuation.core.algorithm.routing.RoutingOptionsToDestinationCalculator
import it.evadid.evacuation.core.algorithm.routing.model.RoutingOption
import it.evadid.evacuation.core.datastructures.maps.MultiHashMapList
import it.evadid.evacuation.core.datastructures.matrix
import it.evadid.evacuation.core.datastructures.matrix.{Neighbourhood, PositionInMatrix}
import it.evadid.evacuation.evacuationGrid.model.{EvaFloorMap, FloorMatrix}

import scala.annotation.tailrec
import scala.collection.MapView

object RoutingMap {

  /** Every cell's ways to every exit it can reach: per exit, one option for each neighbour to step to, with the distance
    * from there. It takes a search per exit, so its cost grows with the exits times the cells.
    */
  def toAllExits(floor: EvaFloorMap, neighbourhood: Neighbourhood): RoutingMap = {
    val calculator = new RoutingOptionsToDestinationCalculator()
    val floorMatrix = new FloorMatrix(floor.floorMatrix)
    val graph = floorMatrix.asGraph(neighbourhood)
    val resultMap = new MultiHashMapList[PositionInMatrix, RoutingOption[PositionInMatrix]]
    floorMatrix.savePositions.map(calculator.routingOptionsMap(graph, _)).foreach(resultMap.addAll)
    resultMap
  }

  /** Every cell's shortest ways to its closest exits: the options of [[toAllExits]] that keep the shortest distance, found
    * in one breadth-first search from all exits at once, since every step costs one.
    */
  def toClosestExits(floor: EvaFloorMap, neighbourhood: Neighbourhood): RoutingMap = {
    val floorMatrix = new FloorMatrix(floor.floorMatrix)
    val graph = floorMatrix.asGraph(neighbourhood)
    type Cell = PositionInMatrix
    /** Options for the cells one step beyond `frontier` (each frontier cell with its closest exits), given the cells
      * already reached.
      */
    @tailrec def search(frontier: Map[Cell, Set[Cell]], distance: Int, reached: Set[Cell],
                        options: List[RoutingOption[Cell]]): List[RoutingOption[Cell]] = {
      val steps = for ((from, exits) <- frontier.toList; edge <- graph.getNeighbours(from) if !reached(edge.dest))
        yield (edge.dest, from, exits)
      if (steps.isEmpty) options
      else {
        val next = steps.groupMapReduce(_._1)(_._3)(_ ++ _)
        val found = for ((cell, from, exits) <- steps; exit <- exits) yield RoutingOption(cell, Some(from), exit, distance + 1.0)
        search(next, distance + 1, reached ++ next.keySet, found ::: options)
      }
    }
    val exits = floorMatrix.savePositions
    val resultMap = new MultiHashMapList[Cell, RoutingOption[Cell]]
    (exits.map(exit => RoutingOption(exit, None, exit, 0.0)).toList ++
      search(exits.map(exit => exit -> Set(exit)).toMap, 0, exits.toSet, Nil)).foreach(option => resultMap.addElement(option.curPos -> option))
    resultMap
  }

  implicit class RoutingMap(rawRoutingMap: MultiHashMapList[PositionInMatrix, RoutingOption[PositionInMatrix]]) {

    def onlyPathsWithRelativelength(maxFactorInclusive: Double): RoutingMap = {
      rawRoutingMap.getCopyWithReplacedValues(routingOptions => {
        val minDistance = routingOptions.minBy(_.remainingDistance).remainingDistance
        val maxAllowedDistance = maxFactorInclusive * minDistance
        val result: Seq[RoutingOption[PositionInMatrix]] = routingOptions.toList.filter(op => op.remainingDistance <= maxAllowedDistance)
        result
      })
    }

    def getRawMap: MultiHashMapList[PositionInMatrix, RoutingOption[PositionInMatrix]] = rawRoutingMap


    def removeMultipleWaysToSingleGoal(): RoutingMap = {
      rawRoutingMap.getCopyWithReplacedValues(routingOptions => {
        val minDistToGoalMap: MapView[matrix.PositionInMatrix, RoutingOption[PositionInMatrix]] = routingOptions.groupBy(_.destination).view.mapValues(ops => ops.minBy(_.remainingDistance))
        val res = routingOptions.filter(option => option.remainingDistance == minDistToGoalMap(option.destination).remainingDistance)
        res
      })
    }

  }


}
