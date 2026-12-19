package it.evadid.evacuation.core.graphic.spritemap

import upickle.default.ReadWriter

import it.evadid.evacuation.core.datastructures.matrix.MatrixPosition

import scala.collection.mutable.ListBuffer


case class FloorSpriteProperties(isFreeTop: Boolean, isFreeTopLeft: Boolean, isFreeLeft: Boolean, isFreeBottomLeft: Boolean, isFreeBottom: Boolean, isFreeBottomRight: Boolean, isFreeRight: Boolean, isFreeTopRight: Boolean) derives ReadWriter {

  private val reachableFromCenter: Set[MatrixPosition] = {
    val buf = ListBuffer.empty[MatrixPosition]
    if (isFreeTop) buf += MatrixPosition(0, -1)
    if (isFreeTopLeft) buf += MatrixPosition(-1, -1)
    if (isFreeLeft) buf += MatrixPosition(-1, 0)
    if (isFreeBottomLeft) buf += MatrixPosition(-1, 1)
    if (isFreeBottom) buf += MatrixPosition(0, 1)
    if (isFreeBottomRight) buf += MatrixPosition(1, 1)
    if (isFreeRight) buf += MatrixPosition(1, 0)
    if (isFreeTopRight) buf += MatrixPosition(1, -1)
    buf += MatrixPosition(0, 0)
    buf.toSet
  }

  def reachableFrom(matrixPosition: MatrixPosition): Set[MatrixPosition] =
    reachableFromCenter.map(old => MatrixPosition(old.x + matrixPosition.x, old.y + matrixPosition.y))

  override val toString: String = {
    "TSP(" +
      (if (isFreeTop) "T" else "_") +
      (if (isFreeTopLeft) "↖" else "_") +
      (if (isFreeLeft) "L" else "_") +
      (if (isFreeBottomLeft) "↙" else "_") +
      (if (isFreeBottom) "B" else "_") +
      (if (isFreeBottomRight) "↘" else "_") +
      (if (isFreeRight) "R" else "_") +
      (if (isFreeTopRight) "↗" else "_") +
      ")"
  }

  def isFullyOpen(): Boolean = isFreeTop && isFreeTopLeft && isFreeLeft && isFreeBottomLeft && isFreeBottom && isFreeBottomRight && isFreeRight && isFreeTopRight

  def isFullyClosed(): Boolean = !isFreeTop && !isFreeTopLeft && !isFreeLeft && !isFreeBottomLeft && !isFreeBottom && !isFreeBottomRight && !isFreeRight && !isFreeTopRight

  def isOneClosed(): Boolean = !isFreeTop || !isFreeTopLeft || !isFreeLeft || !isFreeBottomLeft || !isFreeBottom || !isFreeBottomRight || !isFreeRight || !isFreeTopRight

}

object FloorSpriteProperties {

  val closed: FloorSpriteProperties = FloorSpriteProperties(false, false, false, false, false, false, false, false)
  val open: FloorSpriteProperties = FloorSpriteProperties(true, true, true, true, true, true, true, true)

  /** Every valid code (eight 0/1 flags, from top clockwise via left), decoded once: there are only 256. */
  private val byCode: Map[String, FloorSpriteProperties] = (0 until 256).map { bits =>
    val code = (7 to 0 by -1).map(bit => if ((bits >> bit) & 1) == 1 then '1' else '0').mkString
    code -> FloorSpriteProperties(
      isFreeTop = code.charAt(0) == '1',
      isFreeTopLeft = code.charAt(1) == '1',
      isFreeLeft = code.charAt(2) == '1',
      isFreeBottomLeft = code.charAt(3) == '1',
      isFreeBottom = code.charAt(4) == '1',
      isFreeBottomRight = code.charAt(5) == '1',
      isFreeRight = code.charAt(6) == '1',
      isFreeTopRight = code.charAt(7) == '1')
  }.toMap

  def apply(str: String): Option[FloorSpriteProperties] = byCode.get(str)


}