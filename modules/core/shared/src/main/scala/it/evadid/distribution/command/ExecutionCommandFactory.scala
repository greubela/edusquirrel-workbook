package it.evadid.distribution.command


import it.evadid.core.util.io.JsonText
import it.evadid.distribution.clients.{ExecutionClient, LocalExecutionClient}
import it.evadid.distribution.command.ExecutionInfo.*
import it.evadid.distribution.formats.ExecutionClientResponse.AdditionalLoggingOutput
import it.evadid.util.logging.Logger
import it.evadid.sql.CommandLog
import it.evadid.distribution.commandTypes.*
import it.evadid.util.logging.derived.PrintToStdLogger
import upickle.default
import upickle.default.*

import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}

object ExecutionCommandFactory {
  lazy val knownCommands: Seq[ExecutionCommandFactory[?, ?]] = List(
    UserCommands.loginCommand, UserCommands.updateAccountCommand, UserCommands.createAccountCommand, UserCommands.authMailCommand,
    SQLCommands.StoreToDbCommand, SQLCommands.bulkStoreToDbCommand, SQLCommands.fetchHistoryInformationCommand, SQLCommands.deleteHistoryEventsCommand, SQLCommands.clearValuesDbCommand, SQLCommands.resetUserHistoriesDbCommand,
    MailCommands.sendMailCommand, SubmissionCommands.submitSessionCommand, LLMCommands.completeLLMCommandFactory, LLMCommands.feedbackLlmCommandFactory,
    SqlEditorCommands.execute, WorkerCommands.health, WorkerCommands.parseSnapXml, WorkerCommands.flowchart, WorkerCommands.programAnalysis,
    WorkerCommands.conversionAnalysis, WorkerCommands.calculateQrCode, WorkerCommands.runPython)

  def forName(name: String): Option[ExecutionCommandFactory[?, ?]] = knownCommands.find(_.name == name)
}

/** `requiresLogin`: the backend runs the command only for a verified signed token, so a remote client
  * without a valid token fails it locally instead of sending it.
  * `commandLogFilter` derives the payload stored in the `storeLogIntoTable` audit row; without one the row stores the
  * `privacyFilter` copy. Text logs always use `privacyFilter`.
  */
case class ExecutionCommandFactory[I: ReadWriter, O: ReadWriter](
                                                                  name: String,
                                                                  private val privacyFilter: Option[ujson.Value => ujson.Value] = None,
                                                                  private val commandLogFilter: Option[ujson.Value => ujson.Value] = None,
                                                                  storeLogIntoTable: Option[CommandLog] = Some(CommandLog.CommandAudit),
                                                                  requiresLogin: Boolean = false
                                                                ) {

  given ec: ExecutionContext = ExecutionContext.global

  private def toCommand(data: I): ExecutionCommand = ExecutionCommand(name, upickle.writeJs(data))

  private[distribution] def stripPrivacySensitiveInformation(command: ExecutionCommand): ExecutionCommand =
    privacyFilter.fold(command)(filter => command.copy(json = filter(command.json)))

  private[distribution] def forCommandLog(command: ExecutionCommand): ExecutionCommand =
    commandLogFilter.fold(stripPrivacySensitiveInformation(command))(filter => command.copy(json = filter(command.json)))

  def toLocalExecutionClient(handler: (I, Logger) => Future[O], mayExecuteCommand: (I, Logger) => Boolean = (i, l) => true): ExecutionClient =
    toReportingLocalExecutionClient((input, logger, _) => handler(input, logger), mayExecuteCommand)

  /** A local client whose handler may report updates before its result ([[ExecutionProgress]]). */
  def toReportingLocalExecutionClient(handler: (I, Logger, ExecutionProgress) => Future[O],
      mayExecuteCommand: (I, Logger) => Boolean = (i, l) => true): ExecutionClient = new LocalExecutionClient[I, O] {

    override def canExecuteCommand(executionCommand: ExecutionCommand): Boolean = executionCommand.name == name

    override def rawExecution(logger: Logger, input: I, progress: ExecutionProgress): Future[O] = {
      val mayExecute = mayExecuteCommand(input, logger)
      if (!mayExecute) Future.failed(SerializedException(s"ExecutionCommandFactory(${name}) can or may not execute on input '${toCommand(input).stripPrivacySensitiveInformation().json}'!")) else {
        handler.apply(input, logger, progress)
      }
    }

  }


  def waitAndSendCommandTo(client: ExecutionClient, data: Future[I], logger: Option[Logger] = None): Future[ExecutionSuccess[O]] = {
    val timestampRequested: Instant = Instant.now()
    data.flatMap(inputData => {
      sendCommandTo(client, inputData, logger)
    })
  }

  private def createNewLogger(data: I, command: ExecutionCommand): Logger = {
    val name: String = s"DbSyncViaBackend(${command.name},${data.getClass.getSimpleName})"
    Logger.withNameAndPrefixes(Some(name), PrintToStdLogger.printWarnAndError)
  }

  def sendCommandTo(client: ExecutionClient, data: I, loggerOp: Option[Logger] = None, setTimestampRequested: Option[Instant] = None,
      progress: ExecutionProgress = ExecutionProgress.ignored): Future[ExecutionSuccess[O]] = {
    val timestampRequestedLocal: Instant = Instant.now()
    val useTimestamp: Instant = setTimestampRequested.getOrElse(timestampRequestedLocal)

    val command: ExecutionCommand = toCommand(data)
    val logger: Logger = loggerOp.getOrElse(createNewLogger(data, command))

    val start: String = "Requested Execution of Command " + command.name + " by " + client.getClass.getSimpleName + " at " + useTimestamp + "!\n"
    val mid: String = if (setTimestampRequested.nonEmpty) "    Waited for missing data until: " + timestampRequestedLocal + "\n" else ""
    val end: String = "    Execute command with the following data: " + JsonText.write(command.stripPrivacySensitiveInformation().json)

    logger.logInfo(start + mid + end)

    client.handleCommand[O](logger, command, progress).map {
      case suc: ExecutionSuccess[O] => suc
      case err: ExecutionFailure[_] => throw err.error
    }


  }

}
