package it.evadid.homepage.control.singletons

import it.evadid.workbook.interactions.programming.forms.{ExecutionWorker, ProgramFormCommands, ProgramForms, ProgramWorkers}
import it.evadid.workbook.registry.Commands.given
import it.evadid.workbook.registry.WorkerConfig
import it.evadid.distribution.clients.{ExecutionClient, ExecutionClientChain, ParallelExecutionClient, SharedWorkerExecutionClient, WebWorkerExecutionClient}
import it.evadid.facades.Workers
import it.evadid.homepage.control.startup.ClientRuntimeConfig
import it.evadid.vm.worker.WorkerCommands

import scala.concurrent.duration.FiniteDuration
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/** The workbook workers (`worker.js`) of a page: the shared workers that run its worker jobs side by side, and new
  * workers for runs of their own.
  */
final class PageWorkers {

  /** The page's shared workers ([[WorkerConfig.page]]): program forms, unit tests and the runs graders and sample
    * solutions ask for, each job on the first free worker that takes it, so that a slow comparison holds up no other
    * preview. Each request has its command's time limit; a worker that a job kept past it is replaced. A worker that
    * preloads Python starts with the page and claims the Scala.js startup pool, so the first check need not wait for
    * it; the others start with their first job. None where the environment has no `Worker`: graded runs then draw
    * statically and the page makes program forms itself.
    */
  val shared: Option[ParallelExecutionClient] = Option.when(PageWorkers.available) {
    val workers = WorkerConfig.page.map(config => config -> SharedWorkerExecutionClient(config.commands, () => {
      val worker = WebWorkerExecutionClient.fromWorker(Workers.takeOrCreate(ClientRuntimeConfig.workerUrl), commands = Some(config.commands))
      if config.preloadsPython then WorkerCommands.loadPython.sendCommandTo(worker, WorkerCommands.LoadPythonRequest())
      worker
    }))
    workers.foreach((config, worker) => if config.preloadsPython then worker.prepare())
    ParallelExecutionClient(workers.map(_._2))
  }

  /** A new worker whose requests may take `timeout`, closing it terminates the worker; none where the environment has no
    * `Worker`.
    */
  def isolated(timeout: FiniteDuration): Option[ExecutionWorker] = Option.when(PageWorkers.available) {
    val worker = WebWorkerExecutionClient(ClientRuntimeConfig.workerUrl, timeout)
    ExecutionWorker(worker, () => worker.close())
  }

  /** Programs in the forms the page's editors, previews and graders use, made by the shared workers, and their runs on
    * the same workers or ones of their own. They do not depend on the user. Where no worker answers (the environment has
    * none, it cannot be loaded, its answer cannot be read), the page makes them itself, as they are the same, but not one
    * that ran out of time or was interrupted there, nor one whose job failed ([[ExecutionClientChain]]).
    */
  lazy val programForms: ProgramForms = ProgramForms(
    ExecutionClient(shared.toList :+ ProgramFormCommands.execution),
    ProgramWorkers(ExecutionClient(shared.toList), isolated))
}

object PageWorkers {

  /** Whether the environment has workers (a browser, not jsdom). */
  def available: Boolean = js.typeOf(js.Dynamic.global.Worker) != "undefined"

  /** The workers of this page, started by its state ([[it.evadid.homepage.control.model.FullInfo]]). */
  lazy val page: PageWorkers = PageWorkers()

  /** The page's program forms, also for renderers that have no page state. */
  def programForms: ProgramForms = page.programForms
}
