package it.evadid.evacuation.evacuationFlow.model.evagraph

import it.evadid.core.datastructures.geometry.Point
import it.evadid.evacuation.core.datastructures.graph.Positionable
import upickle.default.{ReadWriter, readwriter}

case class Router(pos: Point[Double], initCapacity: Int, maxCapacity: Int, isExit: Boolean) extends Positionable {
  override def toString: String = "R[" + pos.x + "|" + pos.y + "]"

  def changeX(newVal: Int): Router = copy(pos = Point(newVal.toDouble, pos.y))

  def changeY(newVal: Int): Router = copy(pos = Point(pos.x, newVal.toDouble))

  def changeInit(newVal: Int): Router = copy(initCapacity = newVal)

  def changeMax(newVal: Int): Router = copy(maxCapacity = newVal)

  def setExit(newVal: Boolean): Router = copy(isExit = newVal)

}

object Router {
  // Stored graphs keep the position as an {"x", "y"} object.
  private case class StoredPosition(x: Double, y: Double) derives ReadWriter

  private case class StoredRouter(pos: StoredPosition, initCapacity: Int, maxCapacity: Int, isExit: Boolean) derives ReadWriter

  given ReadWriter[Router] = readwriter[StoredRouter].bimap(
    router => StoredRouter(StoredPosition(router.pos.x, router.pos.y), router.initCapacity, router.maxCapacity, router.isExit),
    stored => Router(Point(stored.pos.x, stored.pos.y), stored.initCapacity, stored.maxCapacity, stored.isExit))

  given ReadWriter[EvaGraphTypes.EvaGraph] = upickle.default.readwriter[EvaGraphModel].bimap(
    graph => {
      require(graph.edges.forall(edge => graph.getDistFromEdge(edge) == edge.content.delayInMs.toDouble),
        "An evacuation graph snapshot requires connection-delay weights")
      EvaGraphModel(graph.nodes.toList, graph.edges.toList)
    }, graph => graph)

  def apply(pos: Point[Double], initCapacity: Int = 0, maxCapacity: Int = 10000, isExit: Boolean = false): Router = new Router(pos, initCapacity, maxCapacity, isExit)

  def at(x: Double, y: Double, initCapacity: Int = 0, maxCapacity: Int = 10000, isExit: Boolean = false): Router =
    Router(Point(x, y), initCapacity, maxCapacity, isExit)

  // Todo remove maxCapacity

}
