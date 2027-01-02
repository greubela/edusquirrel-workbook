package it.evadid.workbook.registry

import it.evadid.distribution.command.ExecutionCommandFactory
import it.evadid.vm.worker.WorkerCommands

/** What a page's shared worker takes and loads when it starts: every worker loads the workbook's code, takes the
  * `commands` named, and with `preloadsPython` starts with the page and loads Pyodide at once, so that the first check
  * need not wait for it. A worker that takes Python jobs but does not preload loads Pyodide with its first one.
  */
final case class WorkerConfig(commands: Set[String], preloadsPython: Boolean)

object WorkerConfig {
  private def names(commands: Seq[ExecutionCommandFactory[?, ?]]): Set[String] = commands.map(_.name).toSet

  /** Everything but Python: program forms, analyses, Snap parsing, QR codes. */
  val workbook: WorkerConfig = WorkerConfig(names(Commands.worker) -- names(WorkerCommands.python), preloadsPython = false)

  /** Every worker job, Python included. */
  def python(preloads: Boolean): WorkerConfig = WorkerConfig(names(Commands.worker), preloadsPython = preloads)

  /** The page's shared workers, from the lightest to the one that can do everything: the first free one that takes a
    * command runs it ([[it.evadid.distribution.clients.ParallelExecutionClient]]). Two take Python; the second starts
    * only while the first is busy.
    */
  val page: Seq[WorkerConfig] = Seq(workbook, python(preloads = true), python(preloads = false))
}
