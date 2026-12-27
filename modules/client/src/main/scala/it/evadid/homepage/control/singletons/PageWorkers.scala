package it.evadid.homepage.control.singletons

import it.evadid.workbook.registry.Commands.given
import it.evadid.distribution.clients.WebWorkerExecutionClient
import it.evadid.facades.Workers
import it.evadid.homepage.control.startup.ClientRuntimeConfig
import it.evadid.homepage.control.analysis.SharedWorker
import it.evadid.workbook.abstractions.IsolatedExecution

import scala.concurrent.duration.FiniteDuration
import scala.scalajs.js

/** The workbook workers (`worker.js`) of one page state ([[it.evadid.homepage.control.model.FullInfo]]): the worker
  * that executes feedback commands and new workers for runs of their own.
  */
final class PageWorkers {

  /** Claims the Scala.js startup pool rather than starting a second worker. */
  lazy val execution: WebWorkerExecutionClient =
    WebWorkerExecutionClient.fromWorker(Workers.takeOrCreate(ClientRuntimeConfig.workerUrl))

  /** A new worker whose requests may take `timeout`, closing it terminates the worker; none where the environment has no
    * `Worker`.
    */
  def isolated(timeout: FiniteDuration): Option[IsolatedExecution] = Option.when(js.typeOf(js.Dynamic.global.Worker) != "undefined") {
    val worker = PageWorkers.create(timeout.toMillis.toDouble)
    IsolatedExecution(worker, () => worker.close())
  }
}

object PageWorkers {

  /** A new workbook worker; `timeoutMilliseconds` bounds each request. Closing it terminates the worker. */
  def create(timeoutMilliseconds: Double): WebWorkerExecutionClient =
    WebWorkerExecutionClient(ClientRuntimeConfig.workerUrl, timeoutMilliseconds)

  /** Static analysis and parsing for every editor and preview of the page. It does not depend on the user, and the
    * renderers that use it ([[it.evadid.homepage.control.analysis.ProgramAnalyzer.shared]])
    * have no page state, so all page states share it.
    */
  lazy val analysis: SharedWorker = SharedWorker(() => create(timeoutMilliseconds = 30000))
}
