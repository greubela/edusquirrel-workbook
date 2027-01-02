package it.evadid.distribution.clients


import it.evadid.distribution.command.*
import it.evadid.core.util.io.ParsingContext
import it.evadid.distribution.formats.ExecutionClientResponse
import it.evadid.core.util.logging.Logger
import java.time.Instant
import scala.concurrent.Future
import scala.util.control.NonFatal
import it.evadid.core.util.error.{FailureCause, SerializedException}

/** Sends each command to the first of `clients` that takes it, and to the next one only if that one gives no answer: a
  * worker that cannot be loaded or has crashed, a server that cannot be reached. An answer, also one that reports an
  * error of the command, is the command's result, since another client would compute the same; so is a request that
  * ran out of time or was interrupted by another's. This finds the handler
  * of a command among clients that each take other commands (the server's and the worker's handlers, the page's worker
  * and backend), and falls back where several take the same commands (the page computing program forms its worker
  * could not).
  */
case class ExecutionClientChain(clients: Seq[ExecutionClient]) extends ExecutionClient {
  def canExecuteCommand(command: ExecutionCommand): Boolean = clients.exists(_.canExecuteCommand(command))

  override def allUnderlyingClients: Seq[ExecutionClient] = clients

  override private[clients] def handleCommandExecution(logger: Logger, command: ExecutionCommand,
      progress: ExecutionProgress): Future[ExecutionClientResponse] = {
    val received = Instant.now()

    def attempt(handlers: Seq[ExecutionClient], failure: Option[SerializedException], tried: Int): Future[ExecutionClientResponse] = handlers match {
      case Seq() =>
        val error = failure.fold(SerializedException.failed(FailureCause.Unavailable, s"ExecutionClientChain: no client for command ${command.name}")) { error =>
          SerializedException(s"ExecutionClientChain: no client answered command ${command.name}; $tried clients tried, the last because: ${ParsingContext.reason(error)}").copy(cause = failure)
        }
        logger.logError(error.msg)
        Future.failed(error)
      case handler +: remaining =>
        // Capture handlers that throw before returning their Future as well as asynchronous failures.
        Future.unit.flatMap(_ => handler.handleCommandExecution(logger, command, progress))
          .map(_.fixReceived(received))
          .recoverWith {
            // Its client ran it and had its whole time, or it was stopped with another's: the caller learns that, and no
            // other client starts it over (the page would block for as long).
            case stopped@(_: ExecutionTimedOut | _: ExecutionInterrupted) => Future.failed(stopped)
            case NonFatal(error) =>
              logger.logWarn(s"Client $handler gave no answer to ${command.name}, trying the next one: ${error.getMessage}")
              attempt(remaining, Some(SerializedException(error)), tried + 1)
          }
    }

    attempt(clients.filter(_.canExecuteCommand(command)), None, 0)
  }
}
