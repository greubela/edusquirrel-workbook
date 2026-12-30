package it.evadid.homepage.control.singletons

import it.evadid.workbook.registry.Commands.given
import it.evadid.distribution.clients.{SharedWorkerExecutionClient, WebWorkerExecutionClient}
import it.evadid.facades.Workers
import it.evadid.homepage.control.startup.ClientRuntimeConfig
import it.evadid.vm.execution.ExecutionLimits
import it.evadid.vm.worker.WorkerCommands
import it.evadid.workbook.abstractions.ExecutionWorker

import scala.concurrent.duration.FiniteDuration
import scala.scalajs.js

/** The workbook workers (`worker.js`) of one page state ([[it.evadid.homepage.control.model.FullInfo]]): the worker
  * that executes feedback commands and new workers for runs of their own.
  */
final class PageWorkers {

  /** The feedback worker: unit tests and the runs graders and sample solutions ask for ([[ExecutionLimits.shared]]),
    * one at a time. Each worker claims the Scala.js startup pool rather than starting a second one and loads Python at
    * once, so the first check need not wait for it; one that a run kept past the time limit is replaced. None where the
    * environment has no `Worker`: graded runs then draw statically.
    */
  val execution: Option[SharedWorkerExecutionClient] = Option.when(PageWorkers.available)(SharedWorkerExecutionClient(() => {
    val worker = WebWorkerExecutionClient.fromWorker(Workers.takeOrCreate(ClientRuntimeConfig.workerUrl),
      ExecutionLimits.shared.maxSeconds * 1000.0)
    WorkerCommands.loadPython.sendCommandTo(worker, WorkerCommands.LoadPythonRequest())
    worker
  }))
  execution.foreach(_.prepare())

  /** A new worker whose requests may take `timeout`, closing it terminates the worker; none where the environment has no
    * `Worker`.
    */
  def isolated(timeout: FiniteDuration): Option[ExecutionWorker] = Option.when(PageWorkers.available) {
    val worker = PageWorkers.create(timeout.toMillis.toDouble)
    ExecutionWorker(worker, () => worker.close())
  }
}

object PageWorkers {

  /** Whether the environment has workers (a browser, not jsdom). */
  def available: Boolean = js.typeOf(js.Dynamic.global.Worker) != "undefined"

  /** A new workbook worker; `timeoutMilliseconds` bounds each request. Closing it terminates the worker. */
  def create(timeoutMilliseconds: Double): WebWorkerExecutionClient =
    WebWorkerExecutionClient(ClientRuntimeConfig.workerUrl, timeoutMilliseconds)

  /** Static analysis and parsing for every editor and preview of the page. It does not depend on the user, and the
    * renderers that use it ([[it.evadid.homepage.control.analysis.ProgramAnalyzer.shared]])
    * have no page state, so all page states share it.
    */
  lazy val analysis: SharedWorkerExecutionClient = SharedWorkerExecutionClient(() => create(timeoutMilliseconds = 30000))
}
