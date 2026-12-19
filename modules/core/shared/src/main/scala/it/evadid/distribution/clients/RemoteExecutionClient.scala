package it.evadid.distribution.clients

import it.evadid.distribution.command.{CommandRegistry, ExecutionCommand, ExecutionProgress}
import it.evadid.distribution.formats.ExecutionClientResponse
import it.evadid.core.util.logging.Logger

import scala.concurrent.Future

trait RemoteExecutionClient extends ExecutionClient {

  def hostname: String

  def port: Int

  /** The commands' destinations and policies. */
  protected given registry: CommandRegistry

  override def canExecuteCommand(executionCommand: ExecutionCommand): Boolean = RemoteExecutionClient.sendsToBackend(executionCommand)

  protected def sendTo(logger: Logger, hostname: String, port: Int, command: ExecutionCommand): Future[ExecutionClientResponse]

  /** HTTP responses arrive whole: progress is not reported. */
  override def handleCommandExecution(logger: Logger, executionCommand: ExecutionCommand,
      progress: ExecutionProgress): Future[ExecutionClientResponse] = {
    sendTo(logger, hostname, port, executionCommand)
  }
}

object RemoteExecutionClient {

  /** Whether a backend client takes `command`: every command but the worker's, which the backend does not run. So a
    * pool of worker and backend never sends a worker command, such as a learner's program, on to the backend when the
    * worker fails or has stopped.
    */
  def sendsToBackend(command: ExecutionCommand)(using registry: CommandRegistry): Boolean = !registry.runsOnWorker(command.name)
}
