package it.evadid.homepage.workbook.syncDestination

import it.evadid.distribution.clients.ExecutionClient
import it.evadid.distribution.command.ExecutionInfo.ExecutionSuccess
import it.evadid.distribution.commandTypes.SQLCommands
import it.evadid.core.datastructures.storage.remote.HistoryRequest
import it.evadid.util.logging.derived.SyncLogger
import it.evadid.workbook.sync.*
import it.evadid.workbook.sync.destination.*
import it.evadid.workbook.sync.destination.SyncDestinationDefinition.SyncDestinationBasedOnHistoryDatabase
import it.evadid.workbook.sync.model.{HistoryInformation, InteractionHistoryJson}
import it.evadid.workbook.history.events.EventId

import scala.concurrent.*

case class DatabaseSyncViaBackendServerHandler(pSyncLogger: SyncLogger, definition: SyncDestinationBasedOnHistoryDatabase,
    backend: ExecutionClient, databaseConfig: it.evadid.sql.DatabaseConfiguration) extends SyncDestinationHistoryHandler {

  private given ec: ExecutionContext = ExecutionContext.global

  override def syncLogger: SyncLogger = pSyncLogger

  private def clearValues(context: UsageContext, limitToKey: Option[String]): Future[SyncSuccess[SyncContext]] = {
    val request = SQLCommands.DeleteInDbRequest(context, limitToKey, databaseConfig, definition.format)
    val exInfoFut: Future[ExecutionSuccess[SyncSuccess[SyncContext]]] = SQLCommands.clearValuesDbCommand.sendCommandTo(backend, request, None, None)
    exInfoFut.map(_.result)(using ec)
  }

  override def clearAllHistories(context: UsageContext)(using ExecutionContext): Future[SyncSuccess[SyncContext]] = {
    val request = SQLCommands.DeleteInDbRequest(context, None, databaseConfig, definition.format, allWorkbooks = true)
    SQLCommands.resetUserHistoriesDbCommand.sendCommandTo(backend, request).map(_.result)
  }

  override def clearValue(context: SyncContext)(implicit ec: ExecutionContext): Future[SyncSuccess[SyncContext]] = {
    clearValues(context.toUsageContext, Some(context.keyForSerialisation))
  }

  override def clearValues(context: UsageContext)(implicit ec: ExecutionContext): Future[SyncSuccess[SyncContext]] = clearValues(context, None)


  override def storeHistory(context: SyncContext, history: InteractionHistoryJson)(using ExecutionContext): Future[SyncSuccess[EventId]] =
    storeHistories(Map(context -> history))

  override def storeHistories(values: Map[SyncContext, InteractionHistoryJson])(using ExecutionContext): Future[SyncSuccess[EventId]] = {
    if values.isEmpty then Future.successful(SyncSuccess.emptyNow()) else {
      val entries = values.toSeq
      val request = SQLCommands.BulkStoreToDbRequest(entries.map(_._1), entries.map(_._2), databaseConfig, definition.format)
      SQLCommands.bulkStoreToDbCommand.sendCommandTo(backend, request).map(_.result)
    }
  }

  override def readHistoryInformation(request: HistoryRequest[SyncContext], strategy: EventSyncStrategy)
      (using ExecutionContext): Future[HistoryInformation] =
    if request.keys.isEmpty then Future.successful(HistoryInformation.empty) else
      SQLCommands.fetchHistoryInformationCommand.sendCommandTo(backend,
        SQLCommands.FetchHistoryInformationRequest(request, strategy, databaseConfig, definition.format)).map(_.result)
}
