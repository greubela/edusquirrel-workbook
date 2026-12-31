package it.evadid.workbook.interactions.clustering

/** What an algorithm needs for `data` whatever the number of clusters, computed once: the merges of a hierarchical
  * clustering. It runs every algorithm that differs from the one it was made for only in k and the start centres.
  */
final case class ClusterSearch(data: ClusterData, dendrogram: Option[Dendrogram]) {
  def run(algorithm: ClusterAlgorithm): ClusterRun = ClusterRun(data, algorithm, dendrogram,
    dendrogram.fold(algorithm.run(data.points))(merged => Seq(merged.clustering(data.points, algorithm.k))))

  /** The results for every number of clusters up to the most there are colours for. */
  def compare(algorithm: ClusterAlgorithm): ClusterComparison = ClusterComparison(data, algorithm.distance,
    (1 to ClusterAlgorithm.maxK.min(data.points.size)).map(k => k -> run(algorithm.withK(k)).result))
}

object ClusterSearch {
  def of(data: ClusterData, algorithm: ClusterAlgorithm): ClusterSearch = ClusterSearch(data, algorithm.dendrogram(data.points))
}
