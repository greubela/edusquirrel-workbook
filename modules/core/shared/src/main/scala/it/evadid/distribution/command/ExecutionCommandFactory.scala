package it.evadid.distribution.command


import it.evadid.core.util.io.JsonText
import it.evadid.distribution.clients.{ExecutionClient, LocalExecutionClient}
import it.evadid.distribution.command.ExecutionInfo.*
import it.evadid.core.util.logging.Logger
import it.evadid.distribution.command.CommandLog
import it.evadid.core.util.logging.derived.PrintToStdLogger
import upickle.default
import upickle.default.*

import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.{DurationInt, FiniteDuration}
import it.evadid.core.util.error.SerializedException

/** `requiresLogin`: the backend runs the command only for a verified signed token, so a remote client
  * without a valid token fails it locally instead of sending it.
  * `commandLogFilter` derives the payload stored in the `storeLogIntoTable` audit row; without one the row stores the
  * `privacyFilter` copy. Text logs always use `privacyFilter`.
  * `timeLimit`: how long a worker may run the command after it started it; a worker that runs past it is stopped
  * ([[it.evadid.distribution.clients.WebWorkerExecutionClient]]), which also ends a program that never yields.
  */
case class ExecutionCommandFactory[I: ReadWriter, O: ReadWriter](
    name: String,
    private val privacyFilter: Option[ujson.Value => ujson.Value] = None,
    private val commandLogFilter: Option[ujson.Value => ujson.Value] = None,
    storeLogIntoTable: Option[CommandLog] = Some(CommandLog.CommandAudit),
    requiresLogin: Boolean = false,
    timeLimit: FiniteDuration = ExecutionCommandFactory.defaultTimeLimit
) {

  given ec: ExecutionContext = ExecutionContext.global

  /** This command alone: its own client needs no other command's policies. */
  private lazy val ownRegistry: CommandRegistry = CommandRegistry(Seq(this), Nil)

  private def toCommand(data: I): ExecutionCommand = ExecutionCommand(name, upickle.writeJs(data))

  def stripPrivacySensitiveInformation(command: ExecutionCommand): ExecutionCommand =
    privacyFilter.fold(command)(filter => command.copy(json = filter(command.json)))

  def forCommandLog(command: ExecutionCommand): ExecutionCommand =
    commandLogFilter.fold(stripPrivacySensitiveInformation(command))(filter => command.copy(json = filter(command.json)))

  /** A local client whose handler starts at once ([[ExecutionProgress.started]]). */
  def toLocalExecutionClient(handler: (I, Logger) => Future[O], mayExecuteCommand: (I, Logger) => Boolean = (i, l) => true): ExecutionClient =
    toReportingLocalExecutionClient((input, logger, progress) => {
      progress.started()
      handler(input, logger)
    }, mayExecuteCommand)

  /** A local client whose handler may report updates before its result ([[ExecutionProgress]]) and reports itself when
    * its work starts ([[ExecutionProgress.started]]), as a job that waits for earlier ones does.
    */
  def toReportingLocalExecutionClient(handler: (I, Logger, ExecutionProgress) => Future[O],
      mayExecuteCommand: (I, Logger) => Boolean = (i, l) => true): ExecutionClient = {
    given CommandRegistry = ownRegistry
    new LocalExecutionClient[I, O] {

      override def canExecuteCommand(executionCommand: ExecutionCommand): Boolean = executionCommand.name == name

      override def rawExecution(logger: Logger, input: I, progress: ExecutionProgress): Future[O] = {
        val mayExecute = mayExecuteCommand(input, logger)
        if (!mayExecute) Future.failed(SerializedException(s"ExecutionCommandFactory(${name}) can or may not execute on input '${stripPrivacySensitiveInformation(toCommand(input)).json}'!")) else {
          handler.apply(input, logger, progress)
        }
      }
    }
  }


  /** Whether `client` has a handler for this command on `data`, to tell a missing service from a failed one. */
  def isHandledBy(client: ExecutionClient, data: I): Boolean = client.canExecuteCommand(toCommand(data))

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
    val end: String = "    Execute command with the following data: " + JsonText.write(stripPrivacySensitiveInformation(command).json)

    logger.logInfo(start + mid + end)

    client.handleCommand[O](logger, command, progress).map {
      case suc: ExecutionSuccess[O] => suc
      case err: ExecutionFailure[_] => throw err.error
    }


  }

}

object ExecutionCommandFactory {
  /** The time limit of a command that names none: a backstop for jobs bounded by their work, such as static analysis. */
  val defaultTimeLimit: FiniteDuration = 30.seconds
}
