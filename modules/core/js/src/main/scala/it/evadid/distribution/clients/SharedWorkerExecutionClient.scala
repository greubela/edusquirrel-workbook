package it.evadid.distribution.clients

import it.evadid.core.datastructures.state.State
import it.evadid.distribution.command.{CommandRegistry, ExecutionCommand, ExecutionInterrupted, ExecutionProgress}
import it.evadid.distribution.formats.ExecutionClientResponse
import it.evadid.core.util.logging.Logger

import scala.concurrent.Future
import scala.util.Try

/** One worker shared by all its users on the page, created on the first request (or by [[prepare]]). A worker that
  * stopped (timeout, crash) refuses commands and is replaced on the next request, which `create` builds; a request
  * that the stop of the worker interrupted ([[ExecutionInterrupted]]) is sent once more, to its replacement. Requests
  * are never cancelled, so each must be bounded: by its work (static analysis and parsing) or by the worker's time
  * limit (a run of a program). The worker is held in a core [[State]], which changes at once: a `Var` changes only after
  * the Airstream transaction it is set in, so several requests within one (the previews of a page rendering together)
  * each started a worker of their own.
  */
final class SharedWorkerExecutionClient(create: () => WebWorkerExecutionClient)(using registry: CommandRegistry)
  extends ExecutionClient {
  private val current = State(Option.empty[WebWorkerExecutionClient])

  override def canExecuteCommand(command: ExecutionCommand): Boolean = registry.runsOnWorker(command.name)

  /** Creates the worker if none is running, without a request, so that it prepares while the page is idle. */
  def prepare(): Unit = worker(None)

  override private[clients] def handleCommandExecution(logger: Logger, command: ExecutionCommand,
      progress: ExecutionProgress): Future[ExecutionClientResponse] =
    send(logger, command, progress).recoverWith { case _: ExecutionInterrupted => send(logger, command, progress) }

  private def send(logger: Logger, command: ExecutionCommand, progress: ExecutionProgress): Future[ExecutionClientResponse] =
    Try(worker(Some(command)).handleCommandExecution(logger, command, progress)).fold(Future.failed, identity)

  /** The running worker, which accepts `command` where one is given; else a new one. */
  private def worker(command: Option[ExecutionCommand]): WebWorkerExecutionClient =
    current.now().filter(client => client.running && command.forall(client.canExecuteCommand)).getOrElse {
      val created = create()
      current.set(Some(created))
      created
    }
}
