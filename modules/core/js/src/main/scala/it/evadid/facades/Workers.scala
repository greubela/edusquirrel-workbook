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

  private val pool = Var(Pool())

  def preheat(count: Int, url: String): Unit = {
    val current = pool.now()
    val created = List.fill(math.max(0, count - current.claimed - current.available.size)) {
      Try(module(url).createLoadedInstance()).fold(
        error => {
          dom.console.warn("Backend worker preheating failed", error.getMessage);
          None
        }, Some(_))
    }.flatten
    pool.update(state => state.copy(available = state.available ++ created))
  }

  def takeOrCreate(url: String): dom.Worker = {
    val current = pool.now()
    val worker = current.available.headOption.getOrElse(module(url).createLoadedInstance())
    pool.update(state => state.copy(
      available = state.available.drop(1), claimed = state.claimed + 1))
    worker
  }
}
