package it.evadid.distribution.clients

import it.evadid.distribution.command.{ExecutionCommand, ExecutionProgress, ExecutionTimedOut}
import it.evadid.distribution.formats.ExecutionClientResponse
import it.evadid.core.util.logging.Logger

import scala.concurrent.Future
import scala.concurrent.duration.FiniteDuration

/** A client whose `command` runs past `limit`, failing as a worker client does when it stops a request. */
final class TimingOutExecutionClient(command: String, limit: FiniteDuration) extends ExecutionClient {
  override def canExecuteCommand(executionCommand: ExecutionCommand): Boolean = executionCommand.name == command

  override private[clients] def handleCommandExecution(logger: Logger, executionCommand: ExecutionCommand,
      progress: ExecutionProgress): Future[ExecutionClientResponse] =
    Future.failed(ExecutionTimedOut(executionCommand.name, limit))
}
