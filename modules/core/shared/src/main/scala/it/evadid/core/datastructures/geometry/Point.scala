package it.evadid.core.datastructures.geometry

import it.evadid.core.util.io.JsonText
import upickle.default.*

final case class Point[T: Fractional](x: T, y: T) {
  private val N = summon[Fractional[T]]

  import N.* // brings +, -, *, etc. as extension ops

  lazy val toDouble = Point[Double](x.toDouble, y.toDouble)
  lazy val asDimension: Dimension[T] = new Dimension[T](x, y)

  def +(that: Point[T]): Point[T] = Point(x + that.x, y + that.y)

  def -(that: Point[T]): Point[T] = Point(x - that.x, y - that.y)

  def dimensionBetweenThisAnd(other: Point[T]): Dimension[T] = {
    Dimension[T](other.x - this.x, other.y - this.y)
  }

  def withDimension(dimension: Dimension[T]): Bounds[T] = Bounds[T](this, dimension)

  def moveWithDimension(dimension: Dimension[T]): Point[T] = Point[T](x + dimension.width, y + dimension.height)

  def distanceToSquared(other: Point[T]): T = {
    val dx = x - other.x
    val dy = y - other.y
    dx * dx + dy * dy
  }

  def distanceTo(other: Point[T]): Double = math.sqrt(distanceToSquared(other).toDouble)

  /** The point at fraction `t` of the way to `other` (0 = this, 1 = other). */
  def between(other: Point[T], t: T): Point[T] = Point(x + (other.x - x) * t, y + (other.y - y) * t)

}

object Point {
  /** How far `pos` is from the line between `start` and `end`. */
  def distanceToSegment(pos: Point[Double], start: Point[Double], end: Point[Double]): Double = {
    val lengthSquared = start.distanceToSquared(end)
    val t = if (lengthSquared == 0) 0.0
    else (((pos.x - start.x) * (end.x - start.x) + (pos.y - start.y) * (end.y - start.y)) / lengthSquared).max(0).min(1)
    pos.distanceTo(start.between(end, t))
  }

  given [T: Fractional](using rw: ReadWriter[T]): ReadWriter[Point[T]] = summon[ReadWriter[(String, String)]].bimap[Point[T]](
    p => (JsonText.write(p.x)(using rw), JsonText.write(p.y)(using rw)),
    (x, y) => Point[T](JsonText.read(x)(using rw), JsonText.read(y)(using rw))
  )


  def fromIntPoint[T: Fractional](x: Int, y: Int): Point[T] = {
    Point[T](intToT(x), intToT(y))
  }

  def intToT[T: Fractional](intValue: Int): T = {
    val N = summon[Fractional[T]]
    import N.*
    fromInt(intValue)
  }

  /** `doubleValue` as a `T`: parsed from its text, else rounded to millionths. */
  def doubleToT[T: Fractional](doubleValue: Double): T = {
    val N = summon[Fractional[T]]
    import N.*
    N.parseString(doubleValue.toString).getOrElse {
      val scale = 1000000
      fromInt((doubleValue * scale).round.toInt) / fromInt(scale)
    }
  }

}
