package it.evadid.workbook.interactions.clustering

import it.evadid.core.datastructures.geometry.Point

import scala.annotation.tailrec

/** The merges of a hierarchical clustering of `leaves` points, in their order: the points are the clusters 0 until
  * `leaves`, and merge i makes the cluster `leaves` + i of two clusters that `distance` parts.
  */
final case class Dendrogram(leaves: Int, merges: Seq[Dendrogram.Merge]) {
  /** The points of every cluster, by its number: a merged one has its left cluster's points before its right one's. */
  private lazy val members: Vector[Vector[Int]] =
    merges.foldLeft(Vector.tabulate(leaves)(Vector(_)))((all, merge) => all :+ (all(merge.left) ++ all(merge.right)))

  /** The points in an order in which no two branches cross. */
  def order: Seq[Int] = members.lastOption.getOrElse(Vector.empty)

  /** The numbers of the clusters left after the merges down to `k` clusters. */
  def cut(k: Int): Seq[Int] = {
    val done = merges.take((leaves - k).max(0))
    val merged = done.flatMap(merge => Seq(merge.left, merge.right)).toSet
    (0 until leaves + done.size).filterNot(merged)
  }

  /** `points` in the `k` clusters of [[cut]], numbered by their first points, each with the mean of its points as centre. */
  def clustering(points: Seq[Point[Double]], k: Int): Clustering = {
    val clusters = cut(k).map(members).sortBy(_.min)
    val clusterOf = clusters.zipWithIndex.flatMap((leaves, i) => leaves.map(_ -> i)).toMap
    val indexed = points.toIndexedSeq
    Clustering(indexed.indices.map(clusterOf.get), clusters.map(leaves => Dendrogram.mean(leaves.map(indexed))))
  }
}

object Dendrogram {
  final case class Merge(left: Int, right: Int, distance: Double)

  private def mean(points: Seq[Point[Double]]): Point[Double] = Point(points.map(_.x).sum / points.size, points.map(_.y).sum / points.size)

  /** A cluster not merged yet: its number, how many points it has and their mean. */
  private final case class Open(id: Int, size: Int, center: Point[Double])

  /** Merges the two nearest clusters of `points` until one is left. */
  def of(points: Seq[Point[Double]], distance: DistanceRule, linkage: Linkage): Dendrogram = {
    val count = points.size
    // The distance of the clusters in two rows, kept up to date in place, as there are up to two thousand rows.
    val between = points.iterator.map(a => points.iterator.map(distance(a, _)).toArray).toArray

    /** The row after `row` nearest to it among `open`, with its distance. */
    def nearestAfter(row: Int, open: Map[Int, Open]): Option[(Int, Double)] =
      (row + 1 until count).iterator.filter(open.contains).map(other => other -> between(row)(other)).minByOption(_._2)

    @tailrec
    def merge(open: Map[Int, Open], nearest: Map[Int, (Int, Double)], done: Vector[Merge]): Vector[Merge] =
      nearest.minByOption { case (row, (_, apart)) => (apart, row) } match {
        case None => done
        case Some((left, (right, apart))) =>
          val (a, b) = (open(left), open(right))
          val size = a.size + b.size
          val joined = Open(count + done.size, size, Point((a.center.x * a.size + b.center.x * b.size) / size, (a.center.y * a.size + b.center.y * b.size) / size))
          val rest = open.removed(right).updated(left, joined)
          rest.foreach((row, other) => if row != left then {
            val (toA, toB) = (between(row)(left), between(row)(right))
            val updated = linkage match {
              case Linkage.Single => toA.min(toB)
              case Linkage.Complete => toA.max(toB)
              case Linkage.Average => (toA * a.size + toB * b.size) / size
              case Linkage.Centroid => distance(joined.center, other.center)
            }
            between(row)(left) = updated
            between(left)(row) = updated
          })
          val updatedNearest = nearest.removed(right).removed(left).flatMap { case entry @ (row, (other, near)) =>
            if other == left || other == right then nearestAfter(row, rest).map(row -> _)
            else if row < left && between(row)(left) < near then Some(row -> (left, between(row)(left)))
            else Some(entry)
          } ++ nearestAfter(left, rest).map(left -> _)
          merge(rest, updatedNearest, done :+ Merge(a.id, b.id, apart))
      }

    val open = points.zipWithIndex.map((point, i) => i -> Open(i, 1, point)).toMap
    Dendrogram(count, merge(open, open.keys.flatMap(row => nearestAfter(row, open).map(row -> _)).toMap, Vector.empty))
  }
}
