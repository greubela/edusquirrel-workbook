package it.evadid.evacuation.evacuationFlow.model.evagraph

import it.evadid.core.datastructures.geometry.Point
import it.evadid.evacuation.core.datastructures.graph.{ImmutableGraphListImpl, Positionable, PositionableEdge, WeightedNeighbourStructure}
import upickle.default.ReadWriter

case class EvaGraphModel(nodesList: List[Router], edgesList: List[PositionableEdge[Router, ConnectionInfo]]) extends ImmutableGraphListImpl[Router, ConnectionInfo, PositionableEdge[Router, ConnectionInfo]](nodesList, edgesList) with WeightedNeighbourStructure[Router, ConnectionInfo, PositionableEdge[Router, ConnectionInfo]] derives ReadWriter {

  def +=(start: Router, dest: Router, parallelism: Integer): EvaGraphModel = {
    val graph = this.addEdge(start, dest, ConnectionInfo(parallelism, ConnectionInfo.getConnectionDelayFromRouterDist(start.distTo(dest))))
    new EvaGraphModel(graph.nodes.toList, graph.edges.toList)
  }

  /** Connects the routers at both positions, creating a router where none stands yet. */
  def +=(start: Point[Double], dest: Point[Double], parallelism: Integer): EvaGraphModel =
    this.+=(routerAt(start), routerAt(dest), parallelism)

  def +=(start: Router, dest: Router, info: ConnectionInfo): EvaGraphModel = {
    val graph = this.addEdge(start, dest, info)
    new EvaGraphModel(graph.nodes.toList, graph.edges.toList)
  }

  override def getDistFromEdge(edge: PositionableEdge[Router, ConnectionInfo]): Double = edge.content.delayInMs

  def routerAt(pos: Point[Double]): Router = nodesList.find(_.pos == pos).getOrElse(Router(pos))

  def closestRouter(pos: Point[Double], exclude: Option[Router] = None): Option[(Router, Double)] =
    Positionable.nearest(nodesList.filterNot(exclude.contains), pos, 1).headOption

  /** Replaces the connections between `a` and `b`, in both directions, by one with `info`. */
  def withConnection(a: Router, b: Router, info: ConnectionInfo): EvaGraphModel = deleteEdgesBetween(a, b).+=(a, b, info)

  /** The connection whose line passes closest to `pos`, if it passes within `maxDistance`. */
  def connectionNear(pos: Point[Double], maxDistance: Double): Option[PositionableEdge[Router, ConnectionInfo]] =
    edgesList.map(edge => edge -> EvaGraphModel.distanceToSegment(pos, edge.start.pos, edge.dest.pos))
      .filter(_._2 <= maxDistance).minByOption(_._2).map(_._1)

  /** The people waiting at the routers when the evacuation starts. */
  def peopleCount: Int = nodesList.map(_.initCapacity).sum

  def exitCount: Int = nodesList.count(_.isExit)

  /** Recomputes every edge delay from its length for people moving at `speedInPxPerS`. */
  def withEdgeSpeed(speedInPxPerS: Int): EvaGraphModel = copy(edgesList = edgesList.map(edge =>
    createEdge(edge.start, edge.dest, ConnectionInfo(edge.content.maxParallelism, edge.pxDist * 1000.0 / speedInPxPerS))))

  //override protected def createInstance(nodes: Seq[Router], edges: Seq[Edge[Router, ConnectionInfo]]): EvaGraphModel=  new EvaGraphModel(nodes.toList, edges.toList)

  override protected def createInstance(nodes: Seq[Router], edges: Seq[PositionableEdge[Router, ConnectionInfo]]): this.type = new EvaGraphModel(nodes.toList, edges.toList).asInstanceOf[this.type]

  override def createEdge(start: Router, dest: Router, info: ConnectionInfo): PositionableEdge[Router, ConnectionInfo] = new PositionableEdge(start, dest, info)


}


object EvaGraphModel {

  private def distanceToSegment(pos: Point[Double], start: Point[Double], end: Point[Double]): Double = {
    val lengthSquared = start.distanceToSquared(end)
    val t = if (lengthSquared == 0) 0.0
    else (((pos.x - start.x) * (end.x - start.x) + (pos.y - start.y) * (end.y - start.y)) / lengthSquared).max(0).min(1)
    pos.distanceTo(start.between(end, t))
  }

  def createInstance(nodes: Seq[Router], edges: Seq[PositionableEdge[Router, ConnectionInfo]]): EvaGraphModel = new EvaGraphModel(nodes.toList, edges.toList)

  def emptyGraph(): EvaGraphModel = new EvaGraphModel(List(), List())

  def createQuickTest(): EvaGraphModel = {

    val left = Router.at(100, 100, 0, 10000, true)
    val right = Router.at(700, 100, 0, 10000, true)

    val r1 = Router.at(200, 50, 10)
    val r2 = Router.at(200, 100)

    val r3 = Router.at(400, 50, 10)
    val r4 = Router.at(400, 100, 2)

    val r5 = Router.at(600, 50, 10)
    val r6 = Router.at(600, 100)

    val r7 = Router.at(300, 150, 10)
    val r8 = Router.at(500, 150, 10)

    val r9 = Router.at(300, 100)
    val r10 = Router.at(500, 100)

    val graph = emptyGraph()
      .+=(r1, r2, 1)
      .+=(r3, r4, 1)
      .+=(r5, r6, 1)

      .+=(r7, r9, 1)
      .+=(r8, r10, 1)

      .+=(left, r2, 2)
      .+=(right, r6, 2)

      .+=(r2, r9, 2)
      .+=(r9, r4, 3)
      .+=(r4, r10, 3)
      .+=(r10, r6, 2)

    graph

  }

  def createSportsHall(offsetX: Int = 0, offsetY: Int = 0): EvaGraphModel = {

    val sportHallNode1 = Router.at(offsetX + 75 + 0 * 90, offsetY + 120, 4)
    val sportHallNode2 = Router.at(offsetX + 75 + 1 * 90, offsetY + 120, 4)
    val sportHallNode3 = Router.at(offsetX + 75 + 2 * 90, offsetY + 120, 4)

    val connectionNode = Router.at(offsetX + 75 + 3 * 90, offsetY + 120)

    val topNode = Router.at(offsetX + 75 + 3 * 90, offsetY + 120 - 90, 5)
    val bottomNode = Router.at(offsetX + 75 + 3 * 90, offsetY + 120 + 90, 5)

    val middleHallwayNode = Router.at(offsetX + 75 + 4 * 90, offsetY + 120)
    val rightHallwayNode = Router.at(offsetX + 75 + 5 * 90, offsetY + 120)

    val exitNode = Router.at(offsetX + 75 + 6 * 90, offsetY + 120, 0, 10000, true)

    val sportHallNode1t = Router.at(offsetX + 75 + 0 * 90, offsetY + 120 - 90, 3)
    val sportHallNode1b = Router.at(offsetX + 75 + 0 * 90, offsetY + 120 + 90, 3)

    val sportHallNode2t = Router.at(offsetX + 75 + 1 * 90, offsetY + 120 - 90, 3)
    val sportHallNode2b = Router.at(offsetX + 75 + 1 * 90, offsetY + 120 + 90, 3)

    val sportHallNode3t = Router.at(offsetX + 75 + 2 * 90, offsetY + 120 - 90, 3)
    val sportHallNode3b = Router.at(offsetX + 75 + 2 * 90, offsetY + 120 + 90, 3)


    emptyGraph()
      .+=(sportHallNode1, sportHallNode2, 8)
      .+=(sportHallNode2, sportHallNode3, 8)
      .+=(sportHallNode3, connectionNode, 8)

      .+=(connectionNode, middleHallwayNode, 8)
      .+=(middleHallwayNode, rightHallwayNode, 8)
      .+=(rightHallwayNode, exitNode, 8)
      .+=(topNode, connectionNode, 2)
      .+=(bottomNode, connectionNode, 2)

      .+=(sportHallNode1t, sportHallNode1, 10)
      .+=(sportHallNode1b, sportHallNode1, 10)

      .+=(sportHallNode2t, sportHallNode2, 10)
      .+=(sportHallNode2b, sportHallNode2, 10)

      .+=(sportHallNode3t, sportHallNode3, 10)
      .+=(sportHallNode3b, sportHallNode3, 10)
  }

  def createQuickTest2(): EvaGraphModel = {
    val r1 = Router.at(100, 100, 2)
    val r2 = Router.at(200, 200, 1)
    val r3 = Router.at(300, 200, 1)
    val r4 = Router.at(400, 100, isExit = true)
    emptyGraph()
      .+=(r1, r2, ConnectionInfo(2, 750))
      .+=(r2, r3, ConnectionInfo(2, 500))
      .+=(r3, r4, ConnectionInfo(3, 750))
  }

  def createHalfMindGraph(): EvaGraphModel = {
    val connections = List(
      (620, 160, 560, 160), (620, 160, 620, 215), (620, 215, 675, 200), (620, 215, 675, 240), (620, 215, 620, 410),
      (620, 410, 560, 410), (620, 410, 560, 450), (620, 410, 560, 450), (620, 410, 620, 520),
      // left (purple)
      (475, 660, 620, 520), (475, 660, 435, 630), (475, 660, 440, 700), (440, 700, 485, 720), (440, 700, 450, 750),
      (440, 700, 290, 850), (290, 850, 250, 800), (290, 850, 250, 800), (290, 850, 250, 880), (250, 880, 285, 920),
      // right (blue)
      (650, 490, 620, 520), (735, 520, 620, 520), (735, 520, 710, 570), (735, 520, 750, 570), (888, 520, 735, 520),
      (888, 520, 870, 480), (888, 520, 900, 480), (888, 520, 1050, 520), (1050, 520, 1020, 560), (1050, 520, 1060, 560),
      (1050, 520, 1190, 520), (1190, 520, 1190, 470),
      // escape (green)
      (1190, 520, 1250, 520), (250, 880, 130, 1000), (620, 160, 620, 40))
    connections.foldLeft(emptyGraph()) { case (graph, (x1, y1, x2, y2)) =>
      graph.+=(Point[Double](x1 / 2, y1 / 2), Point[Double](x2 / 2, y2 / 2), 1)
    }
  }

}
