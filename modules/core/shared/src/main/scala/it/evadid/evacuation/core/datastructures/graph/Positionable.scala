package it.evadid.evacuation.core.datastructures.graph

import it.evadid.core.datastructures.geometry.Point

trait Positionable {
  def pos: Point[Double]

  def distTo(positionable: Positionable): Double = pos.distanceTo(positionable.pos)
}

object Positionable {

  /** The `n` elements closest to `pos`, nearest first, each with its distance. */
  def nearest[T <: Positionable](elements: Seq[T], pos: Point[Double], n: Int): Seq[(T, Double)] = {
    require(n >= 0, "Nearest element count must be nonnegative")
    elements.map(element => element -> element.pos.distanceTo(pos)).sortBy(_._2).take(n)
  }

}
