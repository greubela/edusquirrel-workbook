package it.evadid.core.datastructures.vectorShapes.svg

import it.evadid.core.datastructures.geometry.{Bounds, Dimension, Point}
import it.evadid.core.datastructures.vectorShapes.svg.SvgPathBuilderCommand.*

trait SvgPathBuilder[T: Fractional] {

  // ---- Introspection / results ----
  def absStartPoint: Point[T]

  def toSvgPathD: String

  def current: Point[T]

  def pathPoints: List[Point[T]]

  def bounds: Bounds[T] = Bounds.thatContainsAll(pathPoints)

  def requiresDimension: Dimension[T] = bounds.dimension

  // M / m
  def moveToAbs(endPoint: Point[T]): SvgPathBuilder[T]

  def moveToRel(dimension: Dimension[T]): SvgPathBuilder[T]

  // Z / z
  def closePath(): SvgPathBuilder[T]

  // L / l
  def lineToAbs(point: Point[T]): SvgPathBuilder[T]

  def lineToRel(dimension: Dimension[T]): SvgPathBuilder[T]

  // H / V (modeled in your API as relative widths/heights)
  def horizontalLineWithWidth(width: T): SvgPathBuilder[T]

  def verticalLineWithHeight(height: T): SvgPathBuilder[T]

  def markSpot(size: T): SvgPathBuilder[T] = {
    addCenteredCircle(size)
  }

  // C / c
  def cubicBezierToAbs(
      controlPointStart: Point[T],
      controlPointEnd: Point[T],
      endPoint: Point[T]
  ): SvgPathBuilder[T]

  def cubicBezierToRel(
      controlDimensionStart: Dimension[T],
      controlDimensionEnd: Dimension[T],
      endPointDimension: Dimension[T]
  ): SvgPathBuilder[T]

  // Q / q
  def quadraticBezierToAbs(
      controlPoint: Point[T],
      endPoint: Point[T]
  ): SvgPathBuilder[T]

  def quadraticBezierWithRel(
      controlDimension: Dimension[T],
      endPointDimension: Dimension[T]
  ): SvgPathBuilder[T]

  // a (your convenience helpers)
  def arcToAbs(
      radiusX: T,
      radiusY: T,
      xAxisRotationDeg: T,
      largeArc: Boolean,
      sweep: Boolean,
      endPoint: Point[T]
  ): SvgPathBuilder[T]

  def arcToRel(
      radiusX: T,
      radiusY: T,
      xAxisRotationDeg: T,
      largeArc: Boolean,
      sweep: Boolean,
      dimension: Dimension[T]
  ): SvgPathBuilder[T]

  def addArcToTheTopMoveRight(radius: T): SvgPathBuilder[T]

  def addArcToTheRightMoveBottom(radius: T): SvgPathBuilder[T]

  // convenience macros
  def addCenteredCircle(radius: T): SvgPathBuilder[T]

  def drawBoundRectangle(bounds: Bounds[T]): SvgPathBuilder[T]

  def addCommandBracketDown(segmentWidth: T, destHeight: T): SvgPathBuilder[T] = {
    // width: 4/5*segmentWidth
    val N = summon[Fractional[T]]
    import N.*

    val zero: T = fromInt(0)
    val one: T = segmentWidth / fromInt(5)
    val two: T = one + one
    val three: T = two + one
    val minHeight: T = fromInt(2) * segmentWidth
    val extendLine: T = if (minHeight >= destHeight) fromInt(0) else (destHeight - minHeight) / fromInt(2)

    this
      .cubicBezierToRel(Dimension(-one, zero), Dimension(-two, one), Dimension(-two, two))
      .verticalLineWithHeight(extendLine)
      .cubicBezierToRel(Dimension(zero, two), Dimension(-one, two), Dimension(-two, three))
      .cubicBezierToRel(Dimension(one, one), Dimension(two, one), Dimension(two, three))
      .verticalLineWithHeight(extendLine)
      .cubicBezierToRel(Dimension(zero, one), Dimension(one, two), Dimension(two, two))

  }

  def addControlFlowConnector(segmentWidth: T, invertHeight: Boolean = false): SvgPathBuilder[T]

  // whole-shape transform
  def moveWholePath(dimension: Dimension[T]): SvgPathBuilder[T]

}

object SvgPathBuilder {

  def apply[T: Fractional](startPoint: Point[T]): SvgPathBuilder[T] = SvgPathBuilderImmutable(startPoint)

}
