package it.evadid.core.datastructures.geometry

/** The convex hull of points: the corners of the smallest convex shape that holds them all. */
object ConvexHull {
  /** The corners around the hull of `points`, one after the other, points on an edge left out; the distinct points
    * themselves where they are fewer than three (Andrew's monotone chain).
    */
  def of(points: Seq[Point[Double]]): Seq[Point[Double]] = {
    val sorted = points.distinct.sortBy(p => (p.x, p.y))
    if sorted.size < 3 then sorted else half(sorted) ++ half(sorted.reverse)
  }

  /** One side of the hull from the first to the last of the sorted points, without the last, where the other side starts. */
  private def half(points: Seq[Point[Double]]): Seq[Point[Double]] =
    points.foldLeft(List.empty[Point[Double]])((corners, next) => next :: withoutInner(corners, next)).drop(1).reverse

  @scala.annotation.tailrec
  private def withoutInner(corners: List[Point[Double]], next: Point[Double]): List[Point[Double]] = corners match {
    case last :: before :: _ if turn(before, last, next) <= 0 => withoutInner(corners.tail, next)
    case _ => corners
  }

  /** Positive where the way from `a` over `b` to `c` turns left. */
  private def turn(a: Point[Double], b: Point[Double], c: Point[Double]): Double =
    (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
}
