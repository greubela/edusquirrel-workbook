package it.evadid.server.commands

import it.evadid.core.util.io.JsonText
import it.evadid.workbook.session.user.User
import it.evadid.distribution.command.ExecutionCommand
import it.evadid.workbook.registry.Commands.given
import it.evadid.workbook.interactions.gpt.LLMCommands.MessageHistoryCompletionRequest
import it.evadid.workbook.session.SubmissionCommands.SubmitSessionEvent
import it.evadid.server.BlockingExecution
import it.evadid.server.database.{Database, SqlStatements}
import it.evadid.server.events.llm.LlmCompletion.TokenUsage
import it.evadid.workbook.sync.destination.DatabaseConfigWithCredentials
import it.evadid.distribution.command.CommandLog
import it.evadid.core.util.logging.Logger

import java.sql.Connection
import scala.concurrent.Future
import scala.util.Try
import scala.util.control.NonFatal


/** Records received commands in their [[CommandLog]] table of the backend database, without delaying the command. */
final class CommandLogWriter(database: Option[DatabaseConfigWithCredentials]) {

  /** Writes the log row in the background; failures are logged, never reported to the command. Without a configured
    * database nothing is written (the server warned at startup). Completes with the key of a row that is updated later
    * (a [[CommandLog.FeedbackLlmAudit]] row), otherwise with `None`.
    */
  def record(command: ExecutionCommand, context: CommandAccess.RequestContext, logger: Logger): Future[Option[Long]] =
    (command.storeLogIntoTable, database) match {
      case (Some(log), Some(configured)) => BlockingExecution {
        try Database.withConnection(configured, "storing the command log", logger)(CommandLogWriter.insert(log, command, context, logger, _))
        catch case NonFatal(error) =>
          logger.logExceptionWarn("Could not store command log for " + command.name, error)
          None
      }
      case _ => Future.successful(None)
    }

  /** Adds the provider's token counts to the `feedbackLlmLog` row `row`; failures are logged, never reported. */
  def recordTokens(row: Long, usage: TokenUsage, logger: Logger): Future[Unit] = database.fold(Future.unit) { configured =>
    BlockingExecution {
      try Database.withConnection(configured, "storing LLM token counts", logger)(CommandLogWriter.updateTokens(row, usage, logger, _))
      catch case NonFatal(error) => logger.logExceptionWarn("Could not store LLM token counts for feedback log row " + row, error)
    }
  }
}

object CommandLogWriter {
  /** The payload column: the command's audit copy (see `ExecutionCommandFactory.commandLogFilter`). */
  private[server] def payloadForLog(command: ExecutionCommand): String =
    command.forCommandLog().toJson

  /** The submitted session as typed JSON without destination credentials; an unreadable submission is not logged. */
  private[server] def submittedSessionForLog(command: ExecutionCommand): String =
    JsonText.write(JsonText.read[SubmitSessionEvent](command.json).sessionData.withoutCredentials)

  /** The account a feedback request names, also a local one without a `user` row; absent for unreadable requests. */
  private[server] def requestedUserId(command: ExecutionCommand): Option[String] =
    Try(JsonText.read[MessageHistoryCompletionRequest](command.json)).toOption.flatMap(_.user).map(_.id.text)

  /** Inserts the command's row into `log` on `connection`; returns the key of a row that is updated later. */
  private[commands] def insert(log: CommandLog, command: ExecutionCommand, context: CommandAccess.RequestContext,
      logger: Logger, connection: Connection): Option[Long] = {
    val timestamp = context.received
    val address = context.remoteAddress.getHostAddress
    val userId = context.user.map(_.id).getOrElse(User.Anonymous.id).text
    val statements = SqlStatements(connection, logger)

    def stored(rows: Int): (Boolean, Option[Long]) = (rows > 0, None)

    val (written, key) = log match {
      case CommandLog.CommandAudit => stored(statements.update(insertCommandAudit,
        timestamp, address, command.name, payloadForLog(command), userId, address))
      case CommandLog.SyncAudit => stored(statements.update(insertSyncAudit,
        timestamp, address, command.name, payloadForLog(command), userId, address))
      case CommandLog.FeedbackLlmAudit =>
        val row = statements.insertReturningKey(insertFeedbackLlmAudit, timestamp, address, command.name,
          payloadForLog(command), userId, address, requestedUserId(command).getOrElse(""))
        (row.nonEmpty, row)
      case CommandLog.SessionSubmission => stored(statements.update(insertSessionSubmission,
        timestamp, address, userId, submittedSessionForLog(command)))
    }
    if !written then logger.logWarn("Failed db logging for command: " + command.name + " (" + command.stripPrivacySensitiveInformation().toJson + ")")
    key
  }

  /** Sets the token counts of `feedbackLlmLog` row `row`; a count the provider did not report stays NULL. */
  private[commands] def updateTokens(row: Long, usage: TokenUsage, logger: Logger, connection: Connection): Unit = {
    // A negative bound value stands for "not reported" since bound parameters are never NULL.
    val updated = SqlStatements(connection, logger).update(updateFeedbackLlmTokens,
      usage.input.getOrElse(-1L), usage.output.getOrElse(-1L), row)
    if updated <= 0 then logger.logWarn("Failed to store LLM token counts: feedback log row " + row + " not found")
  }

  private val insertCommandAudit =
    "INSERT INTO `commandLog` (`timestamp`, `origin`, `type`, `payload`, `userid`, `ipAddress`) VALUES (?, ?, ?, ?, ?, ?)"
  private val insertSyncAudit =
    "INSERT INTO `syncedLog` (`timestamp`, `origin`, `type`, `payload`, `userid`, `ipAddress`) VALUES (?, ?, ?, ?, ?, ?)"
  /** An empty `userIdInRequest` parameter stores NULL: the request names no account. */
  private val insertFeedbackLlmAudit =
    "INSERT INTO `feedbackLlmLog` (`timestamp`, `origin`, `type`, `payload`, `userid`, `ipAddress`, `userIdInRequest`) " +
      "VALUES (?, ?, ?, ?, ?, ?, NULLIF(?, ''))"
  private val updateFeedbackLlmTokens =
    "UPDATE `feedbackLlmLog` SET `inputTokenForRequest` = NULLIF(?, -1), `outputTokenForRequest` = NULLIF(?, -1) WHERE `id` = ?"
  private val insertSessionSubmission =
    "INSERT INTO `submissionLog` (`timestamp`, `ipAddress`, `userid`, `sessionDataSerialized`) VALUES (?, ?, ?, ?)"
}
