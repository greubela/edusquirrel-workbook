package it.evadid.workbook.sync

import it.evadid.workbook.session.user.UserId
import it.evadid.core.util.io.JsonText
import it.evadid.distribution.command.ExecutionCommandFactory
import it.evadid.workbook.sync.destination.DatabaseConfiguration
import it.evadid.workbook.sync.destination.DatabaseHistoryFormat
import it.evadid.distribution.command.CommandLog
import it.evadid.workbook.sync.*
import it.evadid.workbook.sync.model.{HistoryInformation, InteractionHistoryJson}
import it.evadid.workbook.sync.remote.HistoryRequest
import it.evadid.workbook.history.events.EventId
import upickle.default.*
import scala.util.Try

object SQLCommands {
  private def redactCredentials(payload: ujson.Value): ujson.Value = payload.objOpt.map { fields =>
    val safe = fields.get("databaseConfig").flatMap(value => Try(JsonText.read[DatabaseConfiguration](value)).toOption)
      .map(config => writeJs[DatabaseConfiguration](config.withoutCredentials)).getOrElse(ujson.Obj("redacted" -> true))
    ujson.Obj.from(fields.toList.filterNot(_._1 == "databaseConfig") :+ ("databaseConfig" -> safe))
  }.getOrElse(ujson.Obj("redacted" -> true))


  trait DbRequest {
    def databaseConfig: DatabaseConfiguration

    def databaseFormat: DatabaseHistoryFormat

    /** The users whose histories the request reads or writes; the backend allows only the signed-in user's own. */
    def ownerUserIds: Seq[UserId]
  }

  case class StoreToDbRequest(
      syncContext: SyncContext,
      history: InteractionHistoryJson,
      databaseConfig: DatabaseConfiguration,
      databaseFormat: DatabaseHistoryFormat
  ) extends DbRequest derives ReadWriter {

    lazy val usageContext: UsageContext = syncContext.toUsageContext

    def ownerUserIds: Seq[UserId] = Seq(syncContext.userId)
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

    def ownerUserIds: Seq[UserId] = syncContexts.map(_.userId)
  }

  /** A read of histories by [[HistoryRequest]]; the strategy selects what the database reports. Answered by
    * [[HistoryInformation.answer]].
    */
  case class FetchHistoryInformationRequest(
      request: HistoryRequest[SyncContext], strategy: EventSyncStrategy,
      databaseConfig: DatabaseConfiguration, databaseFormat: DatabaseHistoryFormat
  ) extends DbRequest derives ReadWriter {
    def ownerUserIds: Seq[UserId] = request.keys.toSeq.map(_.userId).distinct
  }

  /** Deletes the named events, e.g. on deleting an account or migrating a context to another format; never sent by
    * the synchronization itself. The result names the removed events.
    */
  case class DeleteHistoryEventsRequest(
      events: Map[SyncContext, Set[EventId]],
      databaseConfig: DatabaseConfiguration, databaseFormat: DatabaseHistoryFormat
  ) extends DbRequest derives ReadWriter {
    def ownerUserIds: Seq[UserId] = events.keys.toSeq.map(_.userId).distinct
  }

  lazy val bulkStoreToDbCommand: ExecutionCommandFactory[BulkStoreToDbRequest, SyncSuccess[EventId]] =
    ExecutionCommandFactory[BulkStoreToDbRequest, SyncSuccess[EventId]]("sync-histories-to-db-request",
      storeLogIntoTable = Some(CommandLog.SyncAudit), privacyFilter = Some(redactCredentials), requiresLogin = true)

  lazy val fetchHistoryInformationCommand: ExecutionCommandFactory[FetchHistoryInformationRequest, HistoryInformation] =
    ExecutionCommandFactory[FetchHistoryInformationRequest, HistoryInformation]("fetch-history-information-request",
      storeLogIntoTable = Some(CommandLog.SyncAudit), privacyFilter = Some(redactCredentials), requiresLogin = true)

  lazy val deleteHistoryEventsCommand: ExecutionCommandFactory[DeleteHistoryEventsRequest, SyncSuccess[EventId]] =
    ExecutionCommandFactory[DeleteHistoryEventsRequest, SyncSuccess[EventId]]("delete-history-events-request",
      storeLogIntoTable = Some(CommandLog.SyncAudit), privacyFilter = Some(redactCredentials), requiresLogin = true)

}