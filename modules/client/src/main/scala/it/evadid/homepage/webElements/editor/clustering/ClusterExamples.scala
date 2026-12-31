package it.evadid.homepage.webElements.editor.clustering

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.storage.{AsyncCacheFunction, EvaDataCache}
import it.evadid.core.datastructures.state.{Loadable, LoadableSignals}
import it.evadid.core.util.browser.FetchFromRemote
import it.evadid.core.util.logging.derived.ConsoleLogger
import it.evadid.workbook.interactions.clustering.{ClusterData, ClusterDataset, ClusterExample}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** The points of a data set: an example's are read once per page from its file ([[ClusterExample.resource]]). */
object ClusterExamples {
  private val loaded = EvaDataCache[ClusterExample, ClusterData](ConsoleLogger("Cluster examples"), AsyncCacheFunction(example =>
    FetchFromRemote.singleton.fetchBytes(FetchFromRemote.resourceUrl(example.resource)).flatMap(bytes =>
      Future.fromTry(ClusterData.fromCsv(new String(bytes, "UTF-8")).left.map(problem => IllegalArgumentException(problem.text.technical)).toTry))))

  /** The points of `dataset`; an example's file is loaded, which may fail. */
  def data(dataset: ClusterDataset): Signal[Loadable[ClusterData]] = dataset match {
    case ClusterDataset.Own(data) => Val(Loadable.Ready(data))
    case ClusterDataset.Example(example) =>
      loaded.tryLoadingSync(example).toOption.fold(LoadableSignals.fromFuture(loaded.loadAsFuture(example)))(data => Val(Loadable.Ready(data)))
  }
}
