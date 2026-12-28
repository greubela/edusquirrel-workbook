package it.evadid.homepage.workbook.syncDestination

import it.evadid.distribution.clients.ExecutionClient
import it.evadid.distribution.command.ExecutionInfo.ExecutionSuccess
import it.evadid.workbook.sync.SQLCommands
import it.evadid.workbook.sync.remote.HistoryRequest
import it.evadid.core.util.logging.derived.SyncLogger
import it.evadid.workbook.sync.*
import it.evadid.workbook.sync.destination.*
import it.evadid.workbook.sync.destination.SyncDestinationDefinition.SyncDestinationBasedOnHistoryDatabase
import it.evadid.workbook.sync.model.{HistoryInformation, InteractionHistoryJson}
import it.evadid.workbook.history.events.EventId

import scala.concurrent.*
import it.evadid.workbook.sync.destination.DatabaseConfiguration

case class DatabaseSyncViaBackendServerHandler(pSyncLogger: SyncLogger, definition: SyncDestinationBasedOnHistoryDatabase,
    backend: ExecutionClient, databaseConfig: DatabaseConfiguration) extends SyncDestinationHistoryHandler {

  private given ec: ExecutionContext = ExecutionContext.global

  override def syncLogger: SyncLogger = pSyncLogger


  /** Removals are sent as a deletion by ID ([[SQLCommands.deleteHistoryEventsCommand]]); the synchronization never
    * asks a server for one, since servers keep everything they were sent.
    */
  override def storeHistories(values: Map[SyncContext, InteractionHistoryJson], removed: Map[SyncContext, Set[EventId]])
    (using ExecutionContext): Future[SyncSuccess[EventId]] = {
    val stored = if values.isEmpty then Future.successful(SyncSuccess.emptyNow[EventId]()) else {
      val entries = values.toSeq
      val request = SQLCommands.BulkStoreToDbRequest(entries.map(_._1), entries.map(_._2), databaseConfig, definition.format)
      SQLCommands.bulkStoreToDbCommand.sendCommandTo(backend, request).map(_.result)
    }
    val toRemove = removed.filter(_._2.nonEmpty)
    if toRemove.isEmpty then stored else stored.flatMap(success => SQLCommands.deleteHistoryEventsCommand.sendCommandTo(backend,
      SQLCommands.DeleteHistoryEventsRequest(toRemove, databaseConfig, definition.format)).map(deleted => success.combine(deleted.result)))
  }

  override def readHistoryInformation(request: HistoryRequest[SyncContext], strategy: EventSyncStrategy)
    (using ExecutionContext): Future[HistoryInformation] =
    if request.keys.isEmpty then Future.successful(HistoryInformation.empty) else
      SQLCommands.fetchHistoryInformationCommand.sendCommandTo(backend,
        SQLCommands.FetchHistoryInformationRequest(request, strategy, databaseConfig, definition.format)).map(_.result)
}
