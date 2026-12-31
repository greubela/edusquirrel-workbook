package it.evadid.homepage.webElements.editor.clustering

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.state.Loadable
import it.evadid.workbook.interactions.clustering.*

/** What follows from an `experiment`: its points, normalised as it says, and its algorithm's run on them. Each is
  * computed while it is shown and only when something it depends on changes.
  */
final class ClusterLabRun(experiment: Signal[ClusterExperiment]) {
  /** The data set as it is given. */
  val data: Signal[Loadable[ClusterData]] = experiment.map(_.dataset).distinct.flatMapSwitch(ClusterExamples.data)

  /** The data set the algorithm works on. */
  private val normalized: Signal[Loadable[ClusterData]] =
    data.combineWith(experiment.map(_.normalization).distinct).map((data, normalization) => data.map(normalization(_)))

  /** The algorithm for any k: what is left of it changes neither with the slider nor with chosen start centres. */
  private val anyK: Signal[ClusterAlgorithm] = experiment.map(_.algorithm.withK(1)).distinct

  private val search: Signal[Loadable[ClusterSearch]] =
    normalized.combineWith(anyK).map((data, algorithm) => data.map(ClusterSearch.of(_, algorithm)))

  val run: Signal[Loadable[ClusterRun]] =
    search.combineWith(experiment.map(_.algorithm).distinct).map((search, algorithm) => search.map(_.run(algorithm)))

  /** The results for every number of clusters, with random start centres also where the experiment's are chosen; they do
    * not depend on its k.
    */
  val comparison: Signal[Loadable[ClusterComparison]] =
    search.combineWith(anyK).map((search, algorithm) => search.map(_.compare(algorithm)))
}
