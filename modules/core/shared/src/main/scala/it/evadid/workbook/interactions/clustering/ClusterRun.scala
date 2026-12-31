package it.evadid.workbook.interactions.clustering

/** The clusterings of `algorithm` on `data` from its start to its `result`, of which there is at least one, with the
  * merges a hierarchical one is cut from.
  */
final case class ClusterRun(data: ClusterData, algorithm: ClusterAlgorithm, dendrogram: Option[Dendrogram], steps: Seq[Clustering]) {
  def result: Clustering = steps.last
}

/** The results of an algorithm on `data` for several numbers of clusters, with the figures that compare them. */
final case class ClusterComparison(data: ClusterData, distance: DistanceRule, results: Seq[(Int, Clustering)]) {
  def squares: Seq[(Int, Double)] = results.map((k, clustering) => k -> ClusterQuality.withinClusterSquares(data.points, clustering))

  def silhouettes: Seq[(Int, Double)] =
    results.flatMap((k, clustering) => ClusterQuality.averageSilhouetteWidth(data.points, clustering, distance).map(k -> _))
}
