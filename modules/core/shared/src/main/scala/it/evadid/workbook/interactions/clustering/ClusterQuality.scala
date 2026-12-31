package it.evadid.workbook.interactions.clustering

import it.evadid.core.datastructures.geometry.Point

/** How well a clustering fits its points; compared over the number of clusters, it helps to choose k. */
object ClusterQuality {
  /** The sum of the squared (Euclidean) distances of the points to their clusters' centres; the elbow curve shows it. */
  def withinClusterSquares(points: Seq[Point[Double]], clustering: Clustering): Double =
    clustering.centers.zip(clustering.members(points)).map((center, members) => members.map(_.distanceToSquared(center)).sum).sum

  /** The average silhouette width, from -1 to 1: how much nearer a point is to its own cluster than to the next one, on
    * average; a point alone in its cluster counts 0. None with fewer than two clusters that have points.
    */
  def averageSilhouetteWidth(points: Seq[Point[Double]], clustering: Clustering, distance: DistanceRule): Option[Double] = {
    val members = clustering.members(points).filter(_.nonEmpty)
    Option.when(members.size >= 2) {
      val widths = for ((own, i) <- members.zipWithIndex; point <- own) yield {
        def total(cluster: Seq[Point[Double]]): Double = cluster.iterator.map(distance(point, _)).sum
        if own.size == 1 then 0.0 else {
          val inside = total(own) / (own.size - 1)
          val outside = members.indices.iterator.filter(_ != i).map(j => total(members(j)) / members(j).size).min
          if inside == outside then 0.0 else (outside - inside) / inside.max(outside)
        }
      }
      widths.sum / widths.size
    }
  }
}
