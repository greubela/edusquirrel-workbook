package it.evadid.server.database.history

import it.evadid.distribution.commandTypes.SQLCommands.*
import it.evadid.core.util.logging.Logger
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.sync.{EventSyncStrategy, SyncContext, SyncSuccess}
import it.evadid.workbook.sync.model.{HistoryInformation, InteractionHistoryJson}
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.EventId
import java.sql.Connection

/** One JSON history per context row; concurrent merges are serialized by locking that row. Reads are positioned by
  * event time ([[HistoryInformation.Stored.byEventTime]]) and decode whole histories: the layout is a simple fallback.
  */
class BlobHistoryStorage(connection: Connection, logger: Logger) extends HistorySql(connection, logger) {

  import BlobHistoryStorage.*

  protected val contextTable: HistorySql.ContextTableSql = sql

  /** Follows [[InteractionHistoryJson.storing]]: the stored history is read in the sent format and merged with the
    * sent one, or replaced where it cannot be read so; a history that conflicts with it is not stored (reported, none
    * confirmed).
    */
  def store(request: StoreToDbRequest): SyncSuccess[EventId] = transaction {
    val sent = request.history
    val format = sent.format
    val incoming = sent.typedAs[format.type](format)
    val codec = InteractionFormat.codecsFor[format.type](format).historySerializer
    val key = request.syncContext.keyForSerialisation
    val stored = lockedContextRow(request.syncContext, format, Seq(codec.serialize(InteractionHistory.empty[format.type](format)))) { row =>
      row.getString("format") -> row.getString("history_json")
    }
    InteractionHistoryJson.storing(sent)(Some(InteractionHistoryJson(InteractionFormat.fromName(stored._1), stored._2))).fold(error => {
      logger.logExceptionWarn(s"Kept the stored history of $key: it conflicts with the events to store", error)
      SyncSuccess.emptyNow[EventId]()
    }, storing => {
      storing.replaced.foreach(logger.logExceptionWarn(s"Replaced the stored history of $key", _))
      val merged = storing.record.typedAs[format.type](format)
      statements.update(updateHistory, (Seq(format.name, codec.serialize(merged)) ++ HistorySql.identity(request.syncContext)) *)
      SyncSuccess.immutable(incoming.events.ids, storing.kept, merged.events.ids)
    })
  }

  protected def stored(keys: Set[SyncContext], strategy: EventSyncStrategy): Map[SyncContext, HistoryInformation.Stored] =
    HistoryInformation.Stored.byEventTime(readable(strategy, contextRows(keys)(row => row.getString("format") -> row.getString("history_json"))) {
      (format, json) => InteractionHistoryJson(InteractionFormat.fromName(format), json)
    })

  protected def deleteEvents(context: SyncContext, ids: Set[EventId]): Set[EventId] =
    lockedExistingRow(context)(row => InteractionHistoryJson(InteractionFormat.fromName(row.getString("format")), row.getString("history_json")))
      .fold(Set.empty[EventId]) { stored =>
        val format = stored.format
        val history = stored.typedAs[format.type](format)
        val removed = history.events.ids.intersect(ids)
        if removed.nonEmpty then {
          val kept = history.copy(events = history.events.selecting(event => !removed(event.eventId)))
          statements.update(updateHistory, (Seq(format.name, InteractionFormat.codecsFor[format.type](format).historySerializer.serialize(kept)) ++
            HistorySql.identity(context)) *)
        }
        removed
      }
}

object BlobHistoryStorage {
  private val sql = HistorySql.ContextTableSql(
    insertIfAbsent = "INSERT INTO blob_history (program_id,scenario_id,user_id,variable_id,format,history_json) " +
      "VALUES (?,?,?,?,?,?) ON DUPLICATE KEY UPDATE id=id",
    lockRow = "SELECT format,history_json FROM blob_history " +
      "WHERE program_id=? AND scenario_id=? AND user_id=? AND variable_id=? FOR UPDATE",
    selectKeys = "SELECT variable_id,format,history_json FROM blob_history " +
      "WHERE program_id=? AND scenario_id=? AND user_id=? AND JSON_CONTAINS(?, JSON_QUOTE(variable_id))",
    lockDeleted = "SELECT scenario_id,variable_id FROM blob_history " +
      "WHERE program_id=? AND user_id=? AND (?=1 OR scenario_id=?) AND (?=0 OR variable_id=?) FOR UPDATE",
    delete = "DELETE FROM blob_history WHERE program_id=? AND user_id=? AND (?=1 OR scenario_id=?) AND (?=0 OR variable_id=?)")

  private val updateHistory =
    "UPDATE blob_history SET format=?, history_json=? WHERE program_id=? AND scenario_id=? AND user_id=? AND variable_id=?"
}
