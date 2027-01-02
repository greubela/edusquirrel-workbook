package it.evadid.workbook.interactions.programming.forms

import it.evadid.distribution.clients.ExecutionClient

import scala.concurrent.duration.FiniteDuration

/** Where programs run in Pyodide ([[it.evadid.vm.execution.ProgramStop]]): `shared` takes the runs bounded by their
  * limits, one at a time; `isolated` is a new worker for a run that may not end, such as the learner's own. Closing it
  * stops the run, and so does a run that takes longer than the given time, failing with
  * [[it.evadid.distribution.command.ExecutionTimedOut]]. By default there is neither, and what may run statically does.
  */
final case class ProgramWorkers(shared: ExecutionClient = ExecutionClient(Nil), isolated: FiniteDuration => Option[ExecutionWorker] = _ => None)

/** The client a program runs on, and how to `release` it when the run ends or is stopped: closing a worker of the run's
  * own ([[ProgramWorkers.isolated]]) stops the run; the shared one keeps running.
  */
final case class ExecutionWorker(client: ExecutionClient, release: () => Unit)
