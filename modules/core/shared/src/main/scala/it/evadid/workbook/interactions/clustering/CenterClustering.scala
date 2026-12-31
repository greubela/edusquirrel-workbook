package it.evadid.workbook.interactions.clustering

import it.evadid.core.datastructures.geometry.Point

import scala.collection.Searching.search

/** Clustering around centres, as pure functions: every point belongs to its nearest centre, and a step moves the centres
  * until they stay ([[ClusterAlgorithm.KMeans]]).
  */
object CenterClustering {
  /** The most steps of a run; one that has not settled by then stops there. */
  val maxSteps = 100

  /** The mean of `values`, of which there is at least one. */
  def mean(values: Seq[Double]): Double = values.sum / values.size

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

  /** The centres after a step. Lloyd assigns all points to the centres, then moves each centre to its cluster's. MacQueen
    * goes through the points in order and moves the centre a point joins to that of the points that joined it so far in
    * this step. A centre without points stays where it is.
    */
  def step(points: Seq[Point[Double]], centers: Seq[Point[Double]], distance: DistanceRule, rule: CenterRule,
      update: UpdateRule): Seq[Point[Double]] = {
    val empty = Members.none(rule, distance)
    update match {
      case UpdateRule.Lloyd => centers.zip(assign(points, centers, distance).members(points)).map((old, members) =>
        if members.isEmpty then old else members.foldLeft(empty)(_.withPoint(_)).center)
      case UpdateRule.MacQueen =>
        points.foldLeft((centers.toVector, Vector.fill(centers.size)(empty))) { case ((moving, joined), point) =>
          nearest(point, moving, distance).fold((moving, joined)) { i =>
            val members = joined(i).withPoint(point)
            (moving.updated(i, members.center), joined.updated(i, members))
          }
        }._1
    }
  }

  /** The points of a cluster, added one by one, with what their centre is found by, so that one more point needs no new
    * sorting or measuring of the others.
    */
  private sealed trait Members {
    def withPoint(point: Point[Double]): Members

    /** The centre; only of a cluster with points. */
    def center: Point[Double]
  }

  private object Members {
    def none(rule: CenterRule, distance: DistanceRule): Members = rule match {
      case CenterRule.Mean => ByMean(0, 0, 0)
      case CenterRule.Median => ByMedian(Vector.empty, Vector.empty)
      case CenterRule.Medoid => ByDistance(Vector.empty, distance)
    }

    /** How many points there are and the sums of their coordinates. */
    private final case class ByMean(count: Int, x: Double, y: Double) extends Members {
      override def withPoint(point: Point[Double]): Members = ByMean(count + 1, x + point.x, y + point.y)

      override def center: Point[Double] = Point(x / count, y / count)
    }

    /** The points' coordinates, each in ascending order. */
    private final case class ByMedian(xs: Vector[Double], ys: Vector[Double]) extends Members {
      override def withPoint(point: Point[Double]): Members = copy(xs = inserted(xs, point.x), ys = inserted(ys, point.y))

      override def center: Point[Double] = Point(middle(xs), middle(ys))

      private def middle(sorted: Vector[Double]): Double = (sorted((sorted.size - 1) / 2) + sorted(sorted.size / 2)) / 2

      private def inserted(sorted: Vector[Double], value: Double): Vector[Double] = sorted.patch(sorted.search(value).insertionPoint, Seq(value), 0)
    }

    /** Each point with the sum of its distances to the others. */
    private final case class ByDistance(points: Vector[(Point[Double], Double)], distance: DistanceRule) extends Members {
      override def withPoint(point: Point[Double]): Members =
        copy(points.map((other, sum) => (other, sum + distance(other, point))) :+ (point, points.map((other, _) => distance(other, point)).sum))

      override def center: Point[Double] = points.minBy(_._2)._1
    }
  }
}
