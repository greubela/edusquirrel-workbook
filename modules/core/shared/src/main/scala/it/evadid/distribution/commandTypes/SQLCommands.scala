package it.evadid.distribution.commandTypes

import it.evadid.core.util.io.JsonText
import it.evadid.core.util.io.serializer.DefaultSerializer.given
import it.evadid.distribution.command.ExecutionCommandFactory
import it.evadid.sql.DatabaseConfiguration
import it.evadid.sql.DatabaseHistoryFormat
import it.evadid.sql.CommandLog
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.sync.*
import it.evadid.workbook.sync.model.{HistoryInformation, InteractionHistoryJson}
import it.evadid.core.datastructures.storage.remote.HistoryRequest
import it.evadid.workbook.history.events.EventId
import upickle.default.*

object SQLCommands {
  private def redactCredentials(payload: ujson.Value): ujson.Value = payload.objOpt.map { fields =>
    val safe = fields.get("databaseConfig").flatMap(value => scala.util.Try(JsonText.read[DatabaseConfiguration](value)).toOption)
      .map(config => writeJs[DatabaseConfiguration](config.withoutCredentials)).getOrElse(ujson.Obj("redacted" -> true))
    ujson.Obj.from(fields.toList.filterNot(_._1 == "databaseConfig") :+ ("databaseConfig" -> safe))
  }.getOrElse(ujson.Obj("redacted" -> true))


  trait DbRequest {
    def databaseConfig: DatabaseConfiguration

    def databaseFormat: DatabaseHistoryFormat

    /** The users whose histories the request reads or writes; the backend allows only the signed-in user's own. */
    def ownerUserIds: Seq[String]
  }

  case class StoreToDbRequest(
                               syncContext: SyncContext,
                               history: InteractionHistoryJson,
                               databaseConfig: DatabaseConfiguration,
                               databaseFormat: DatabaseHistoryFormat
                             ) extends DbRequest derives ReadWriter {

    lazy val usageContext: UsageContext = syncContext.toUsageContext

    def ownerUserIds: Seq[String] = Seq(syncContext.userId)
  }

  /** Parallel contexts and envelopes preserve each key while sending one request per flush. */
  case class BulkStoreToDbRequest(
      syncContexts: Seq[SyncContext], histories: Seq[InteractionHistoryJson],
      databaseConfig: DatabaseConfiguration, databaseFormat: DatabaseHistoryFormat
  ) extends DbRequest derives ReadWriter {
    require(syncContexts.size == histories.size, "Every history requires exactly one sync context")
    require(syncContexts.distinct.size == syncContexts.size, "Bulk histories must have distinct sync contexts")
    def entries: Seq[StoreToDbRequest] = syncContexts.zip(histories).map((context, history) =>
      StoreToDbRequest(context, history, databaseConfig, databaseFormat))

    def ownerUserIds: Seq[String] = syncContexts.map(_.userId)
  }

  /** A read of histories by [[HistoryRequest]]; the strategy selects what the database reports. Answered by
    * [[HistoryInformation.answer]].
    */
  case class FetchHistoryInformationRequest(
      request: HistoryRequest[SyncContext], strategy: EventSyncStrategy,
      databaseConfig: DatabaseConfiguration, databaseFormat: DatabaseHistoryFormat
  ) extends DbRequest derives ReadWriter {
    def ownerUserIds: Seq[String] = request.keys.toSeq.map(_.userId).distinct
  }

  /** Deletes the named events, e.g. on deleting an account or migrating a context to another format; never sent by
    * the synchronization itself. The result names the removed events.
    */
  case class DeleteHistoryEventsRequest(
      events: Map[SyncContext, Set[EventId]],
      databaseConfig: DatabaseConfiguration, databaseFormat: DatabaseHistoryFormat
  ) extends DbRequest derives ReadWriter {
    def ownerUserIds: Seq[String] = events.keys.toSeq.map(_.userId).distinct
  }

  case class DeleteInDbRequest(
                                usageContext: UsageContext,
                                limitToKey: Option[String],
                                databaseConfig: DatabaseConfiguration,
                                databaseFormat: DatabaseHistoryFormat,
                                allWorkbooks: Boolean = false
                              ) extends DbRequest derives ReadWriter {
    require(!allWorkbooks || limitToKey.isEmpty, "An all-workbook reset cannot be restricted to one variable.")

    def ownerUserIds: Seq[String] = Seq(usageContext.userId)
  }


  lazy val StoreToDbCommand: ExecutionCommandFactory[StoreToDbRequest, SyncSuccess[EventId]] = ExecutionCommandFactory[StoreToDbRequest, SyncSuccess[EventId]](
    "sync-to-db-request", storeLogIntoTable = Some(CommandLog.SyncAudit), privacyFilter = Some(redactCredentials),
    requiresLogin = true
  )

  lazy val bulkStoreToDbCommand: ExecutionCommandFactory[BulkStoreToDbRequest, SyncSuccess[EventId]] =
    ExecutionCommandFactory[BulkStoreToDbRequest, SyncSuccess[EventId]]("sync-histories-to-db-request",
      storeLogIntoTable = Some(CommandLog.SyncAudit), privacyFilter = Some(redactCredentials), requiresLogin = true)

  lazy val fetchHistoryInformationCommand: ExecutionCommandFactory[FetchHistoryInformationRequest, HistoryInformation] =
    ExecutionCommandFactory[FetchHistoryInformationRequest, HistoryInformation]("fetch-history-information-request",
      storeLogIntoTable = Some(CommandLog.SyncAudit), privacyFilter = Some(redactCredentials), requiresLogin = true)

  lazy val deleteHistoryEventsCommand: ExecutionCommandFactory[DeleteHistoryEventsRequest, SyncSuccess[EventId]] =
    ExecutionCommandFactory[DeleteHistoryEventsRequest, SyncSuccess[EventId]]("delete-history-events-request",
      storeLogIntoTable = Some(CommandLog.SyncAudit), privacyFilter = Some(redactCredentials), requiresLogin = true)

  // A distinct command prevents an older server from acknowledging a reset
  // while ignoring its all-workbook scope and deleting only the current workbook.
  lazy val resetUserHistoriesDbCommand: ExecutionCommandFactory[DeleteInDbRequest, SyncSuccess[SyncContext]] = ExecutionCommandFactory[DeleteInDbRequest, SyncSuccess[SyncContext]](
    "reset-user-histories-in-db-request", storeLogIntoTable = Some(CommandLog.SyncAudit), privacyFilter = Some(redactCredentials),
    requiresLogin = true
  )

  lazy val clearValuesDbCommand: ExecutionCommandFactory[DeleteInDbRequest, SyncSuccess[SyncContext]] = ExecutionCommandFactory[DeleteInDbRequest, SyncSuccess[SyncContext]](
    "clear-values-in-db-request", storeLogIntoTable = Some(CommandLog.SyncAudit), privacyFilter = Some(redactCredentials),
    requiresLogin = true
  )

}