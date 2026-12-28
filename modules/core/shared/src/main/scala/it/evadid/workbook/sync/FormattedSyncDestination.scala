package it.evadid.workbook.sync

import it.evadid.workbook.sync.remote.*
import it.evadid.core.util.logging.derived.SyncLogger
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.sync.model.InteractionHistoryJson
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.model.InteractionEntry
import it.evadid.workbook.history.events.{EventId, InteractionEvent}
import scala.concurrent.{ExecutionContext, Future}
import scala.util.Try

/** Codec boundary between a typed event cache and a self-describing destination: requests pass as they are, answers
  * are typed per key, so that one unreadable history is discarded without hiding the others.
  */
case class FormattedSyncDestination[F <: InteractionFormat](information: SyncInformationWithContext, format: F)
  extends RemoteHistoryReaderWriter[SyncContext, F] {
  private given ExecutionContext = ExecutionContext.global

  private val handler = information.handler

  override def keepsOnlySelection: Boolean = information.syncInformation.keepsOnlySelection

  val reader: RemoteHistoryDataReader[SyncContext, F] = new RemoteHistoryDataReader[SyncContext, F] {
    def fetch(logger: SyncLogger, request: HistoryRequest[SyncContext], strategy: EventSyncStrategy): Future[HistoryResponse[SyncContext, F]] =
      if request.keys.isEmpty then Future.successful(HistoryResponse.empty) else
        handler.readHistoryInformation(request, strategy).map { answer =>
          if InteractionEntry.isMissing(answer) then throw IllegalStateException(s"${information.syncInformation.syncDestination} answered no histories")
          HistoryResponse(typed(logger, answer.historyOnlyLatest), typed(logger, answer.full),
            Option(answer.metadataOnly).getOrElse(Map.empty), Option(answer.cursors).getOrElse(Map.empty))
        }

    override def flush(logger: SyncLogger, forceFlush: Boolean): Unit = handler.flush(forceFlush)
  }

  private def typed(logger: SyncLogger, histories: Map[SyncContext, InteractionHistoryJson]): Map[SyncContext, Seq[InteractionEvent[F]]] =
    Option(histories).getOrElse(Map.empty).flatMap { (key, history) =>
      Try(require(!InteractionEntry.isMissing(history), "The history is missing"))
        .flatMap(_ => history.typedAs(format).toRight(IllegalArgumentException(s"The history has the format ${history.format.persistedName}")).toTry)
        .map { typed =>
          history.reportUnreadable(key.keyForSerialisation, logger.logExceptionWarn)
          typed.events.values.toList
        }.fold(
        error => {
          logger.logExceptionWarn(s"Discarded the unreadable history of ${key.keyForSerialisation}", error);
          None
        },
        events => Some(key -> events))
    }

  val writer: RemoteHistoryDataWriter[SyncContext, F] = new RemoteHistoryDataWriter[SyncContext, F] {
    /** A history that cannot be encoded is reported and left out; its events stay unconfirmed. */
    def writeAll(logger: SyncLogger, values: Map[SyncContext, InteractionHistory[F]], removed: Map[SyncContext, Set[EventId]])
    : Future[SyncSuccess[EventId]] =
      handler.storeHistories(values.flatMap((key, history) => Try(InteractionHistoryJson.fromHistory(format, history)).fold(
        error => {
          logger.logExceptionWarn(s"Left out the history of ${key.keyForSerialisation} that cannot be encoded", error);
          None
        },
        encoded => Some(key -> encoded))), removed)

    override def flush(logger: SyncLogger, forceFlush: Boolean): Unit = handler.flush(forceFlush)
  }
}
