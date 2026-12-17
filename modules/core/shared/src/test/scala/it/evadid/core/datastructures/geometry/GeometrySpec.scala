package it.evadid.core.datastructures.geometry

import munit.FunSuite

class GeometrySpec extends FunSuite {
  test("points measure squared distances and dimensions grow, shrink and convert") {
    assertEquals(Point[Double](1.0, 2.0).distanceToSquared(Point[Double](4.0, 6.0)), 25.0)
    assertEquals(Point[Double](1.0, 2.0).distanceTo(Point[Double](4.0, 6.0)), 5.0)
    assertEquals(Point[Double](0.0, 0.0).between(Point[Double](3.0, 5.0), 0.5), Point[Double](1.5, 2.5))
    assertEquals(Point[Double](2.0, 4.0).between(Point[Double](8.0, 0.0), 1.0), Point[Double](8.0, 0.0))
    val dimension = Dimension[Double](1, 2)
    assertEquals(dimension.area, 2.0)
    assertEquals(dimension.ensureAtLeastAsBigAs(5.0, 1.0), Dimension[Double](5, 2))
    assertEquals(dimension.ensureWidth(5), Dimension[Double](5, 2))
    assertEquals(dimension.ensureHeight(6), Dimension[Double](1, 6))
    assertEquals(dimension.increaseSize(1, 1), Dimension[Double](2, 3))
    assertEquals(dimension.increaseSize(Dimension[Double](2, 3)), Dimension[Double](3, 5))
    assertEquals(dimension.decreaseSize(Dimension[Double](1, 1)), Dimension[Double](0, 1))
    assertEquals(dimension.asPoint, Point[Double](1, 2))
  }

  test("bounds from corner points, a center or no points at all, and growing bounds") {
    val bounds = Bounds.fromPoints(Point[Double](1.0, 2.0), Point[Double](4.0, 6.0))
    assertEquals(bounds.dimension, Dimension[Double](3.0, 4.0))
    assertEquals(bounds.centerPoint, Point[Double](2.5, 4.0))
    assertEquals(Bounds.fromCenter(Point[Double](3.0, 4.0), Dimension[Double](2.0, 2.0)).startPoint, Point[Double](2.0, 3.0))
    assertEquals(Bounds(Point[Double](0, 0), Dimension[Double](1, 1)).ensureAtLeastAsBigAs(Dimension[Double](2, 3)).dimension, Dimension[Double](2, 3))
    val empty = Bounds.thatContainsAll[Double](Seq.empty)
    assertEquals((empty.startPoint, empty.dimension), (Point[Double](0, 0), Dimension[Double](0, 0)))
  }
}
