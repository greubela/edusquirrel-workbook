package it.evadid.workbook.sync

import it.evadid.core.datastructures.storage.remote.*
import it.evadid.core.util.io.serializer.DefaultSerializer
import it.evadid.util.logging.derived.SyncLogger
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.sync.model.InteractionHistoryJson
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.model.InteractionEntry
import it.evadid.workbook.history.events.{EventId, InteractionEvent}
import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}

/** Codec boundary between a typed event cache and a self-describing destination.
  *
  * The handlers read histories by time window, so every query is answered in full: a listing reads the window from
  * its cursor (the latest event time read, as [[DefaultSerializer.instantText]], which sorts by time), details read the
  * whole history and keep the requested events.
  */
case class FormattedSyncDestination[F <: InteractionFormat](information: SyncInformationWithContext, format: F)
    extends RemoteHistoryReaderWriter[SyncContext, F] {
  private given ExecutionContext = ExecutionContext.global
  private val handler = information.handler

  val reader: RemoteHistoryDataReader[SyncContext, F] = new RemoteHistoryDataReader[SyncContext, F] {
    def fetch(logger: SyncLogger, request: HistoryRequest[SyncContext], strategy: EventSyncStrategy): Future[HistoryResponse[SyncContext, F]] =
      Future.traverse(request.queries) {
        case HistoryQuery.AllKnown(keys) => listed(logger, keys.toSeq, Instant.MIN, strategy)
        case HistoryQuery.StoredSince(cursors) => Future.traverse(cursors.groupMap(_._2)(_._1).toSeq)((cursor, keys) =>
          listed(logger, keys.toSeq, Instant.parse(cursor.position), strategy)).map(_.foldLeft(HistoryResponse.empty)(combine))
        case HistoryQuery.Details(events) => read(logger, events.keys.toSeq, Instant.MIN, strategy).map(histories =>
          HistoryResponse(Map.empty, histories.map((key, read) => key -> read.filter(event => events(key)(event.eventId))), Map.empty, Map.empty))
      }.map(_.foldLeft(HistoryResponse.empty)(combine))

    override def flush(logger: SyncLogger, forceFlush: Boolean): Unit = handler.flush(forceFlush)
  }

  /** Every event from `starting` on, with each key's cursor at its latest event (or at `starting` for none). */
  private def listed(logger: SyncLogger, keys: Seq[SyncContext], starting: Instant, strategy: EventSyncStrategy)
      : Future[HistoryResponse[SyncContext, F]] =
    read(logger, keys, starting, strategy).map(histories => HistoryResponse(Map.empty, histories, Map.empty,
      keys.map(key => key -> histories.get(key).flatMap(_.map(_.timestamp).maxOption).filter(_ != Instant.MIN)
        .orElse(Option.when(starting != Instant.MIN)(starting)).map(time => RemoteCursor(DefaultSerializer.instantText(time))))
        .collect { case (key, Some(cursor)) => key -> cursor }.toMap))

  private def combine(first: HistoryResponse[SyncContext, F], second: HistoryResponse[SyncContext, F]): HistoryResponse[SyncContext, F] =
    HistoryResponse(first.historyOnlyLatest ++ second.historyOnlyLatest,
      (first.full.keySet ++ second.full.keySet).map(key => key -> (first.full.getOrElse(key, Nil) ++ second.full.getOrElse(key, Nil))).toMap,
      first.metadataOnly ++ second.metadataOnly, first.cursors ++ second.cursors)

  /** Each history is typed separately: one unreadable record is discarded without hiding the others. */
  private def read(logger: SyncLogger, keys: Seq[SyncContext], starting: Instant, strategy: EventSyncStrategy)
      : Future[Map[SyncContext, Seq[InteractionEvent[F]]]] =
    if keys.isEmpty then Future.successful(Map.empty) else
      handler.readHistoriesInRange(information.usageContext, keys, starting, Instant.MAX, strategy).map { histories =>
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

  val writer: RemoteHistoryDataWriter[SyncContext, F] = new RemoteHistoryDataWriter[SyncContext, F] {
    /** A history that cannot be encoded is reported and left out; its events stay unconfirmed. */
    def writeAll(logger: SyncLogger, values: Map[SyncContext, InteractionHistory[F]]): Future[SyncSuccess[EventId]] =
      handler.storeHistories(values.flatMap((key, history) => scala.util.Try(InteractionHistoryJson.fromHistory(format, history)).fold(
        error => { logger.logExceptionWarn(s"Left out the history of ${key.keyForSerialisation} that cannot be encoded", error); None },
        encoded => Some(key -> encoded))))
    override def flush(logger: SyncLogger, forceFlush: Boolean): Unit = handler.flush(forceFlush)
  }
}
