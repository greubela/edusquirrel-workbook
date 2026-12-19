package it.evadid.distribution.clients


import it.evadid.core.util.io.JsonText
import it.evadid.distribution.command.*
import it.evadid.distribution.formats.ExecutionClientResponse
import it.evadid.core.util.logging.Logger
import it.evadid.core.util.logging.derived.PrintToStdLogger
import upickle.default.*

import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}

trait ExecutionClient {

  protected given ExecutionContext = ExecutionContext.global

  def canExecuteCommand(executionCommand: ExecutionCommand): Boolean

  /** Executes `executionCommand`; updates it reports before its result go to `progress`. */
  private[clients] def handleCommandExecution(logger: Logger, executionCommand: ExecutionCommand,
      progress: ExecutionProgress): Future[ExecutionClientResponse]

  /** Serialized response for transport servers, without requiring the result type. */
  final def executeResponse(logger: Logger, command: ExecutionCommand,
      progress: ExecutionProgress = ExecutionProgress.ignored): Future[ExecutionClientResponse] =
    handleCommandExecution(logger, command, progress)

  protected def defaultLogger: Logger = Logger.withNameAndPrefixes(Some(this.getClass.getSimpleName), PrintToStdLogger.printWarnAndError)

  def handleCommand[T: ReadWriter](logger: Logger, executionCommand: ExecutionCommand,
                                      progress: ExecutionProgress = ExecutionProgress.ignored): Future[ExecutionInfo[T]] = {
    val timestampRequested: Instant = Instant.now()
    handleCommandExecution(logger, executionCommand, progress)
      .map { response =>
        // A backend body `null` is read as a null reference; reading through it is fatal in development Scala.js builds.
        require(response != null, s"${executionCommand.name} received no response")
        response.parse[T](logger, executionCommand, timestampRequested)
      }
  }

  def handleCommand[T: ReadWriter](executionCommand: ExecutionCommand)(using CommandRegistry): Future[ExecutionInfo[T]] = {
    val logger = defaultLogger
    logger.logWarn("Creating a new logger for command " + executionCommand.name + " with body: " + JsonText.write(executionCommand.stripPrivacySensitiveInformation().json))
    handleCommand(logger, executionCommand)
  }

  def allUnderlyingClients: Seq[ExecutionClient] = List(this)

  def pooledWith(other: ExecutionClient): ExecutionClient = ExecutionClientPool(allUnderlyingClients ++ other.allUnderlyingClients)

}

object ExecutionClient {


  def apply(clients: Seq[ExecutionClient]): ExecutionClient = ExecutionClientPool(clients)


}




