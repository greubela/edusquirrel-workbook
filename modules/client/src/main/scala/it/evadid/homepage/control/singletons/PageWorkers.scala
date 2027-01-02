package it.evadid.homepage.control.singletons

import it.evadid.workbook.interactions.programming.forms.{ExecutionWorker, ProgramFormCommands, ProgramForms, ProgramWorkers}
import it.evadid.workbook.registry.Commands.given
import it.evadid.distribution.clients.{ExecutionClient, SharedWorkerExecutionClient, WebWorkerExecutionClient}
import it.evadid.facades.Workers
import it.evadid.homepage.control.startup.ClientRuntimeConfig
import it.evadid.vm.execution.ExecutionLimits
import it.evadid.vm.worker.WorkerCommands

import scala.concurrent.duration.FiniteDuration
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/** The workbook workers (`worker.js`) of a page: the worker that executes feedback commands, new workers for runs of their
  * own, and the worker that makes the page's [[programForms]].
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

  /** Programs in the forms the page's editors, previews and graders use, made by a worker of their own, and their runs on
    * the workers above. They do not depend on the user. Where the worker gives no result (the environment has none, it
    * cannot be loaded, the request failed or was interrupted again after it was sent once more), the page makes them
    * itself, as they are the same, but not one that ran out of time there.
    */
  lazy val programForms: ProgramForms = ProgramForms(
    ExecutionClient(Option.when(PageWorkers.available)(SharedWorkerExecutionClient(() => PageWorkers.create(timeoutMilliseconds = 30000))).toList
      :+ ProgramFormCommands.execution),
    ProgramWorkers(ExecutionClient(execution.toList), isolated))
}

object PageWorkers {

  /** Whether the environment has workers (a browser, not jsdom). */
  def available: Boolean = js.typeOf(js.Dynamic.global.Worker) != "undefined"

  /** A new workbook worker; `timeoutMilliseconds` bounds each request. Closing it terminates the worker. */
  def create(timeoutMilliseconds: Double): WebWorkerExecutionClient =
    WebWorkerExecutionClient(ClientRuntimeConfig.workerUrl, timeoutMilliseconds)

  /** The workers of this page, started by its state ([[it.evadid.homepage.control.model.FullInfo]]). */
  lazy val page: PageWorkers = PageWorkers()

  /** The page's program forms, also for renderers that have no page state. */
  def programForms: ProgramForms = page.programForms
}
