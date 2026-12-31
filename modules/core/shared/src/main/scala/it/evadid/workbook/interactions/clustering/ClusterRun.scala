package it.evadid.workbook.interactions.clustering

/** The clusterings of `algorithm` on `data` from its start to its `result`, of which there is at least one. */
final case class ClusterRun(data: ClusterData, algorithm: ClusterAlgorithm, steps: Seq[Clustering]) {
  def result: Clustering = steps.last
}

object ClusterRun {
  def of(data: ClusterData, algorithm: ClusterAlgorithm): ClusterRun = ClusterRun(data, algorithm, algorithm.run(data.points))
}

/** The results of an algorithm on `data` for several numbers of clusters, with the figures that compare them. */
final case class ClusterComparison(data: ClusterData, distance: DistanceRule, results: Seq[(Int, Clustering)]) {
  def squares: Seq[(Int, Double)] = results.map((k, clustering) => k -> ClusterQuality.withinClusterSquares(data.points, clustering))

  def silhouettes: Seq[(Int, Double)] =
    results.flatMap((k, clustering) => ClusterQuality.averageSilhouetteWidth(data.points, clustering, distance).map(k -> _))
}

object ClusterComparison {
  /** The results for every number of clusters up to the most there are colours for. */
  def of(data: ClusterData, algorithm: ClusterAlgorithm): ClusterComparison =
    ClusterComparison(data, algorithm.distance, algorithm.results(data.points, 1 to ClusterAlgorithm.maxK.min(data.points.size)))
}
