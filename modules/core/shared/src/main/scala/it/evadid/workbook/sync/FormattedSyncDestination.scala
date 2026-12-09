package it.evadid.workbook.sync

import it.evadid.core.datastructures.storage.remote.{RemoteHistoryDataReader, RemoteHistoryDataWriter, RemoteHistoryReaderWriter}
import it.evadid.util.logging.derived.SyncLogger
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.sync.model.InteractionHistoryJson
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.model.InteractionEntry
import it.evadid.workbook.history.events.{EventId, InteractionEvent}
import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}

/** Codec boundary between a typed event cache and a self-describing destination. */
case class FormattedSyncDestination[F <: InteractionFormat](information: SyncInformationWithContext, format: F)
    extends RemoteHistoryReaderWriter[SyncContext, F] {
  private given ExecutionContext = ExecutionContext.global
  private val handler = information.handler
  private val strategy = information.syncInformation.syncStrategy

  val reader: RemoteHistoryDataReader[SyncContext, F] = new RemoteHistoryDataReader[SyncContext, F] {
    def fetchEventsBetween(logger: SyncLogger, keys: Seq[SyncContext], starting: Instant, until: Instant,
        selection: EventSyncStrategy): Future[Map[SyncContext, Seq[InteractionEvent[F]]]] =
      // Each history is typed separately: one unreadable record is discarded without hiding the others.
      handler.readHistoriesInRange(information.usageContext, keys, starting, until, selection).map { histories =>
        if InteractionEntry.isMissing(histories) then throw IllegalStateException(s"${information.syncInformation.syncDestination} answered no histories")
        histories
      }.map(_.flatMap { (key, history) =>
        scala.util.Try {
          require(!InteractionEntry.isMissing(history), "The history is missing")
          history.typedAs(format).events.values.toList
        }.fold(
          error => { logger.logExceptionWarn(s"Discarded the unreadable history of ${key.keyForSerialisation}", error); None },
          events => Some(key -> events))
      })

    override def flush(logger: SyncLogger, forceFlush: Boolean): Unit = handler.flush(forceFlush)
  }

  val writer: RemoteHistoryDataWriter[SyncContext, F] = new RemoteHistoryDataWriter[SyncContext, F] {
    def writeForKey(logger: SyncLogger, key: SyncContext, value: InteractionHistory[F]): Future[SyncSuccess[EventId]] = writeAll(logger, Map(key -> value))
    /** A history that cannot be encoded is reported and left out; its events stay unconfirmed. */
    def writeAll(logger: SyncLogger, values: Map[SyncContext, InteractionHistory[F]]): Future[SyncSuccess[EventId]] =
      handler.storeHistories(values.flatMap((key, history) => scala.util.Try(InteractionHistoryJson.fromHistory(format, history)).fold(
        error => { logger.logExceptionWarn(s"Left out the history of ${key.keyForSerialisation} that cannot be encoded", error); None },
        encoded => Some(key -> encoded))))
    override def flush(logger: SyncLogger, forceFlush: Boolean): Unit = handler.flush(forceFlush)
  }
}
