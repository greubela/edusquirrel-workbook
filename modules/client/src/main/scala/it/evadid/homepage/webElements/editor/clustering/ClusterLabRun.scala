package it.evadid.homepage.webElements.editor.clustering

import com.raquo.laminar.api.L.*
import it.evadid.workbook.interactions.clustering.*

/** What follows from an `experiment`: its points, normalised as it says, and its algorithm's run on them. Each is
  * computed while it is shown and only when something it depends on changes.
  */
final class ClusterLabRun(experiment: Signal[ClusterExperiment]) {
  import ClusterLabRun.*

  /** The data set as it is given; none while an example loads. */
  val data: Signal[Option[ClusterData]] = experiment.map(_.dataset).distinct.flatMapSwitch(ClusterExamples.data)

  /** The data set the algorithm works on. */
  private val normalized: Signal[Option[ClusterData]] =
    data.combineWith(experiment.map(_.normalization).distinct).map((data, normalization) => data.map(normalization(_)))

  val run: Signal[Option[Run]] = normalized.combineWith(experiment.map(_.algorithm).distinct).map((data, algorithm) =>
    data.map(found => Run(found, algorithm, algorithm.run(found.points))))

  /** The results for every number of clusters, with random start centres also where the experiment's are chosen; they do
    * not depend on its k.
    */
  val comparison: Signal[Option[Comparison]] = normalized.combineWith(experiment.map(_.algorithm.withK(1)).distinct).map((data, algorithm) =>
    data.map(found => Comparison(found, algorithm.distance, algorithm.results(found.points, 1 to ClusterAlgorithm.maxK.min(found.points.size)))))
}

object ClusterLabRun {
  /** The clusterings of `algorithm` on `data` from its start to its `result`, of which there is at least one. */
  final case class Run(data: ClusterData, algorithm: ClusterAlgorithm, steps: Seq[Clustering]) {
    def result: Clustering = steps.last
  }

  final case class Comparison(data: ClusterData, distance: DistanceRule, results: Seq[(Int, Clustering)]) {
    def squares: Seq[(Int, Double)] = results.map((k, clustering) => k -> ClusterQuality.withinClusterSquares(data.points, clustering))

    def silhouettes: Seq[(Int, Double)] =
      results.flatMap((k, clustering) => ClusterQuality.averageSilhouetteWidth(data.points, clustering, distance).map(k -> _))
  }
}
