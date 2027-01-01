package it.evadid.workbook.interactions.clustering

import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.language.LanguageMapContentId
import upickle.default.ReadWriter

/** Points that are known to belong together, named `name` and drawn in the cluster colour `color`. */
case class NeighbourGroup(name: LanguageMapContentId, color: Int, points: Seq[Point[Double]]) derives ReadWriter

/** k-nearest neighbours on `groups`: a `newPoint` is assigned to the group most of its k nearest points are in. The
  * coordinates are those of a picture, so y runs downwards.
  */
case class NearestNeighbours(groups: Seq[NeighbourGroup], newPoint: Point[Double]) derives ReadWriter {

  /** All points with the index of their group, the nearest to the new point first. */
  lazy val byDistance: Seq[(Point[Double], Int)] =
    groups.zipWithIndex.flatMap((group, index) => group.points.map(_ -> index)).sortBy((point, _) => DistanceRule.Euclidean(point, newPoint))

  /** How many of the `k` nearest points are in each group. */
  def votes(k: Int): Seq[Int] = {
    val nearest = byDistance.take(k).map(_._2)
    groups.indices.map(group => nearest.count(_ == group))
  }

  /** The indices of the groups with the most of the `k` nearest points: one the point is assigned to, several for a tie,
    * which assigns it to none, and none for k = 0.
    */
  def winners(k: Int): Seq[Int] = {
    val counts = votes(k)
    counts.indices.filter(group => counts(group) > 0 && counts(group) == counts.max)
  }
}
