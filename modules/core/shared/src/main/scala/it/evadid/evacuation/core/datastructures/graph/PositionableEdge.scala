package it.evadid.evacuation.core.datastructures.graph

import it.evadid.core.datastructures.geometry.Point
import upickle.default.*

class PositionableEdge[N <: Positionable, A](start: N, dest: N, info: A) extends Edge[N, A](start, dest, info) with Positionable {
  override def pos: Point[Double] = start.pos.between(dest.pos, 0.5)

  def pxDist: Double = start.distTo(dest)

}

object PositionableEdge {
  given [N <: Positionable : ReadWriter, A: ReadWriter]: ReadWriter[PositionableEdge[N, A]] =
    readwriter[Edge[N, A]].bimap(
      edge => Edge(edge.start, edge.dest, edge.content),
      edge => new PositionableEdge(edge.start, edge.dest, edge.content))
}
