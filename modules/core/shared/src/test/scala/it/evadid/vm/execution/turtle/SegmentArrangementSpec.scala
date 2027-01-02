package it.evadid.vm.execution.turtle

import it.evadid.core.datastructures.geometry.Point
import it.evadid.vm.execution.turtle.TurtleDrawingComparison.Segment

class SegmentArrangementSpec extends munit.FunSuite {
  private def segment(fromX: Double, fromY: Double, toX: Double, toY: Double): Segment =
    Segment(Point(fromX, fromY), Point(toX, toY))

  test("a line drawn again, also backwards, has the same pieces in the direction it was drawn") {
    val crossed = SegmentArrangement(
      Vector(segment(0, 0, 10, 0), segment(4, -5, 4, 5), segment(10, 0, 0, 0), segment(0, 0, 10, 0)), 1e-7)

    def path(index: Int): Seq[(Double, Double)] = crossed.pieces(index).flatMap(piece => List(piece.from, piece.to))
      .map(crossed.points(_)).map(point => (point.x, point.y))

    assertEquals(path(0), Seq((0.0, 0.0), (4.0, 0.0), (4.0, 0.0), (10.0, 0.0)))
    assertEquals(path(2), path(0).reverse)
    assertEquals(path(3), path(0))
    assertEquals(crossed.pieces(2).map(_.key).toSet, crossed.pieces(0).map(_.key).toSet)
  }

  test("points within the tolerance are one point, also on either side of a grid cell's border") {
    val points = SegmentArrangement(Vector(segment(-0.04, 0, 5, 5), segment(0.04, 0, 5, -5)), 0.1).points
    assertEquals(points.size, 3)
  }
}
