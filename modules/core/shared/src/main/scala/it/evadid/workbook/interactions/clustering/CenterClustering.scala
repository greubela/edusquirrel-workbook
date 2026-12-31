package it.evadid.workbook.interactions.clustering

import it.evadid.core.datastructures.geometry.Point

import scala.collection.Searching.search

/** Clustering around centres, as pure functions: every point belongs to its nearest centre, and a step moves the centres
  * until they stay ([[ClusterAlgorithm.KMeans]], [[ClusterAlgorithm.KMedoids]]).
  */
object CenterClustering {
  /** The most steps of a run; one that has not settled by then stops there. */
  val maxSteps = 100

  /** The index of the centre nearest to `point` (the first of equally near ones); none without centres. */
  def nearest(point: Point[Double], centers: Seq[Point[Double]], distance: DistanceRule): Option[Int] =
    centers.indices.minByOption(i => distance(point, centers(i)))

  def assign(points: Seq[Point[Double]], centers: Seq[Point[Double]], distance: DistanceRule): Clustering =
    Clustering(points.map(nearest(_, centers, distance)), centers)

  /** The clusterings by `start` and by the centres after each `step`, until a step leaves them where they are. */
  def run(points: Seq[Point[Double]], start: Seq[Point[Double]], distance: DistanceRule,
      step: Seq[Point[Double]] => Seq[Point[Double]]): Seq[Clustering] = {
    val moves = Iterator.iterate(start)(step).take(maxSteps + 1).sliding(2).takeWhile {
      case Seq(before, after) => before != after
      case _ => false
    }.map(_.last).toSeq
    (start +: moves).map(assign(points, _, distance))
  }

  /** The centres after a step of k-means. Lloyd assigns all points to the centres, then moves each centre to its
    * cluster's. MacQueen goes through the points in order and moves the centre a point joins to that of the points that
    * joined it so far in this step. A centre without points stays where it is.
    */
  def kMeansStep(points: Seq[Point[Double]], centers: Seq[Point[Double]], distance: DistanceRule, rule: CenterRule,
      update: UpdateRule): Seq[Point[Double]] = update match {
    case UpdateRule.Lloyd => moved(points, centers, distance)(members =>
      Point(rule.of(members.map(_.x).toIndexedSeq.sorted), rule.of(members.map(_.y).toIndexedSeq.sorted)))
    case UpdateRule.MacQueen =>
      points.foldLeft((centers.toVector, Vector.fill(centers.size)(Sorted(Vector.empty, Vector.empty)))) { case ((moving, joined), point) =>
        nearest(point, moving, distance).fold((moving, joined)) { i =>
          val members = joined(i).withPoint(point)
          (moving.updated(i, Point(rule.of(members.xs), rule.of(members.ys))), joined.updated(i, members))
        }
      }._1
  }

  /** The coordinates of points, each in ascending order. */
  private final case class Sorted(xs: Vector[Double], ys: Vector[Double]) {
    def withPoint(point: Point[Double]): Sorted = Sorted(inserted(xs, point.x), inserted(ys, point.y))

    private def inserted(sorted: Vector[Double], value: Double): Vector[Double] =
      sorted.patch(sorted.search(value).insertionPoint, Seq(value), 0)
  }

  /** The centres after a step of k-medoids: each moves to the point of its cluster nearest to all others. */
  def kMedoidsStep(points: Seq[Point[Double]], centers: Seq[Point[Double]], distance: DistanceRule): Seq[Point[Double]] =
    moved(points, centers, distance)(members => members.minBy(candidate => members.iterator.map(distance(candidate, _)).sum))

  /** Each centre at `center` of the points nearest to it; one without points stays where it is. */
  private def moved(points: Seq[Point[Double]], centers: Seq[Point[Double]], distance: DistanceRule)
      (center: Seq[Point[Double]] => Point[Double]): Seq[Point[Double]] =
    centers.zip(assign(points, centers, distance).members(points)).map((old, members) => if members.isEmpty then old else center(members))
}
