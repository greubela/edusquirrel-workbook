package it.evadid.facades

import com.raquo.airstream.state.Var
import it.evadid.core.util.browser.FetchFromRemote
import it.evadid.core.util.browser.NativeResource
import org.scalajs.dom

import scala.scalajs.js
import scala.util.Try

object Workers {
  /** Nothing to run on the page: a worker loads its own script, which the browser is hinted to fetch early. */
  private def dependency(url: String, options: dom.WorkerOptions): ExternalDependency[dom.Worker] = {
    FetchFromRemote.singleton.hint(Seq(NativeResource.Script(url)))
    NativeRuntime(Nil, () => true).dependency(new dom.Worker(url, options))
  }

  /** A module worker: Pyodide 314 and later load only into module workers. */
  def module(url: String): ExternalDependency[dom.Worker] =
    dependency(url, js.Dynamic.literal(`type` = "module").asInstanceOf[dom.WorkerOptions])

  private case class Pool(available: List[dom.Worker] = Nil, claimed: Int = 0)

  /** The preheated workers and claimed count of each worker script URL. */
  private val pools = Var(Map.empty[String, Pool])

  private def pool(url: String): Pool = pools.now().getOrElse(url, Pool())

  private def updatePool(url: String)(change: Pool => Pool): Unit =
    pools.update(all => all.updated(url, change(all.getOrElse(url, Pool()))))

  def preheat(count: Int, url: String): Unit = {
    val current = pool(url)
    val created = List.fill(math.max(0, count - current.claimed - current.available.size)) {
      Try(module(url).createLoadedInstance()).fold(
        error => {
          dom.console.warn("Backend worker preheating failed", error.getMessage);
          None
        }, Some(_))
    }.flatten
    updatePool(url)(state => state.copy(available = state.available ++ created))
  }

  /** A preheated worker of `url`, or a new one; workers of other URLs are never handed out. */
  def takeOrCreate(url: String): dom.Worker = {
    val worker = pool(url).available.headOption.getOrElse(module(url).createLoadedInstance())
    updatePool(url)(state => state.copy(available = state.available.drop(1), claimed = state.claimed + 1))
    worker
  }
}
