package it.evadid.distribution.clients


import it.evadid.distribution.command.*
import it.evadid.core.util.io.ParsingContext
import it.evadid.distribution.formats.ExecutionClientResponse
import it.evadid.core.util.logging.Logger
import java.time.Instant
import scala.concurrent.Future
import scala.util.control.NonFatal
import it.evadid.core.util.error.SerializedException

case class ExecutionClientPool(clients: Seq[ExecutionClient]) extends ExecutionClient {
  def canExecuteCommand(command: ExecutionCommand): Boolean = clients.exists(_.canExecuteCommand(command))

  override def allUnderlyingClients: Seq[ExecutionClient] = clients

  override private[clients] def handleCommandExecution(logger: Logger, command: ExecutionCommand,
      progress: ExecutionProgress): Future[ExecutionClientResponse] = {
    val received = Instant.now()

    def attempt(handlers: Seq[ExecutionClient], failure: Option[SerializedException], tried: Int): Future[ExecutionClientResponse] = handlers match {
      case Seq() =>
        val message = failure.fold(s"ExecutionClientPool: no handler for command ${command.name} registered!") { error =>
          s"ExecutionClientPool: all handlers for command ${command.name} failed! $tried handlers tried; last handler failed because: ${ParsingContext.reason(error)}"
        }
        logger.logError(message)
        Future.failed(SerializedException(message).copy(cause = failure))
      case handler +: remaining =>
        logger.logInfo(s"Tried execution with handler $handler at ${Instant.now()} (prior failures: ${failure.map(_.msg).getOrElse("none")})")
        // Capture handlers that throw before returning their Future as well as asynchronous failures.
        Future.unit.flatMap(_ => handler.handleCommandExecution(logger, command, progress))
          .map(_.fixReceived(received).throwIfContainsError)
          .recoverWith {
            // Its client had the request's whole time: the caller learns that, and no other handler starts it over.
            case timedOut: ExecutionTimedOut => Future.failed(timedOut)
            case NonFatal(error) =>
              logger.logError(s"Execution Client $handler failed execution at ${Instant.now()}, trying next handler!\n${error.getMessage}")
              attempt(remaining, Some(SerializedException(error)), tried + 1)
          }
    }

    attempt(clients.filter(_.canExecuteCommand(command)), None, 0)
  }
}
