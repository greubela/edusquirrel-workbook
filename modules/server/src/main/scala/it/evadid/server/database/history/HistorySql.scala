package it.evadid.server.database.history

import it.evadid.distribution.commandTypes.SQLCommands.{BulkStoreToDbRequest, DeleteHistoryEventsRequest, DeleteInDbRequest, FetchHistoryInformationRequest, StoreToDbRequest}
import it.evadid.server.database.{Database, SqlStatements}
import it.evadid.util.logging.Logger
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.sync.model.{HistoryInformation, InteractionHistoryJson}
import it.evadid.workbook.sync.{EventSyncStrategy, SyncContext, SyncSuccess, UsageContext}
import it.evadid.workbook.history.events.EventId
import java.sql.{Connection, ResultSet}

/** Shared statements, row identity and transaction ownership for both history layouts. All SQL is constant text. */
abstract class HistorySql(connection: Connection, logger: Logger) {
  import HistorySql.*

  protected final val statements = SqlStatements(connection, logger)

  /** Constant SQL of the table holding one row per sync context. */
  protected def contextTable: ContextTableSql

  def store(request: StoreToDbRequest): SyncSuccess[EventId]

  /** The stored histories of `keys` that can be read, narrowed to the strategy's selection. */
  protected def stored(keys: Set[SyncContext], strategy: EventSyncStrategy): Map[SyncContext, HistoryInformation.Stored]

  /** Removes the events of `context` among `ids` from its locked row, reporting the removed ones. */
  protected def deleteEvents(context: SyncContext, ids: Set[EventId]): Set[EventId]

  /** The database decides what to send in full ([[HistoryInformation.answer]]): the latest answer with its feedback,
    * new and requested events; the others only as metadata.
    */
  final def fetch(request: FetchHistoryInformationRequest): HistoryInformation = transaction {
    HistoryInformation.answer(request.request, stored(request.request.keys, request.strategy), inFull = false)
  }

  /** Deletes events by ID; their context keeps its format until it holds no events. */
  final def delete(request: DeleteHistoryEventsRequest): SyncSuccess[EventId] = transaction {
    SyncSuccess.removed(request.events.toSeq.sortBy((context, _) => (context.programId, context.scenarioId, context.userId, context.keyForSerialisation))
      .flatMap((context, ids) => deleteEvents(context, ids)).toSet)
  }

  /** One transaction and deterministic lock order across the entire network batch. */
  final def storeAll(request: BulkStoreToDbRequest): SyncSuccess[EventId] = transaction {
    request.entries.sortBy { entry =>
      val context = entry.syncContext
      (context.programId, context.scenarioId, context.userId, context.keyForSerialisation)
    }
      .foldLeft(SyncSuccess.emptyNow[EventId]())((result, entry) => result.combine(store(entry)))
  }

  /** Deletes the request's context rows (with their events), reporting the removed contexts. */
  final def delete(request: DeleteInDbRequest): SyncSuccess[SyncContext] = transaction {
    val context = request.usageContext
    // Bound as `(? = 1 OR scenario_id = ?)` and `(? = 0 OR variable_id = ?)`.
    val parameters = Seq(context.programId, context.userId, if request.allWorkbooks then 1L else 0L, context.scenarioId) ++
      SqlStatements.optionalFilter(request.limitToKey)
    val removed = statements.query(contextTable.lockDeleted, parameters*)(row =>
      SyncContext(context.programId, row.getString(1), context.userId, row.getString(2))).toSet
    statements.update(contextTable.delete, parameters*)
    SyncSuccess.removed(removed)
  }

  /** Inserts the context's row unless present, then locks it until the transaction ends and reads it. `read` also
    * receives whether the stored format is `format`: a context keeps one format, so events of another are ignored
    * while it holds any (see [[ignoredFormat]]).
    */
  protected final def lockedContextRow[A](context: SyncContext, format: InteractionFormat, initial: Seq[String])
                                         (read: (ResultSet, Boolean) => A): A = {
    val key = identity(context)
    statements.update(contextTable.insertIfAbsent, (key ++ (format.name +: initial))*)
    statements.query(contextTable.lockRow, key*)(row => read(row, row.getString("format") == format.name)).head
  }

  /** The rows of `keys`, as (sync context, stored value). */
  protected final def contextRows[A](keys: Set[SyncContext])(read: ResultSet => A): Seq[(SyncContext, A)] =
    keys.groupBy(_.toUsageContext).toSeq.flatMap { (context, contexts) =>
      val values = Seq(context.programId, context.scenarioId, context.userId)
      statements.query(contextTable.selectKeys, (values :+ jsonArray(contexts.toSeq.map(_.keyForSerialisation)))*)(row =>
        context.toSyncContext(row.getString("variable_id")) -> read(row))
    }

  /** Locks the existing row of `context`, if any, until the transaction ends and reads it. */
  protected final def lockedExistingRow[A](context: SyncContext)(read: ResultSet => A): Option[A] =
    statements.query(contextTable.lockRow, identity(context)*)(read).headOption

  /** Decodes stored records and selects the strategy's events; an unreadable one is discarded and reported, the
    * others still load.
    */
  protected final def readable[S](strategy: EventSyncStrategy, stored: Seq[(SyncContext, S)])(decode: S => InteractionHistoryJson)
      : Map[SyncContext, InteractionHistoryJson] =
    InteractionHistoryJson.readable(stored)(decode, strategy,
      (key, error) => logger.logExceptionWarn(s"Discarded the unreadable history of ${key.keyForSerialisation}", error))

  /** Reports a history sent under another format than its context's, which holds events: it is not stored. */
  protected final def ignoredFormat(context: SyncContext, sent: InteractionFormat, stored: String): SyncSuccess[EventId] = {
    logger.logExceptionWarn(s"Ignored the history of ${context.keyForSerialisation} to store",
      IllegalArgumentException(s"It has the format ${sent.name}, the stored one $stored"))
    SyncSuccess.emptyNow[EventId]()
  }

  protected final def transaction[A](run: => A): A = Database.transaction(connection)(run)
}

object HistorySql {
  /** Constant statements of a context table. Parameters: the four-part [[identity]]; `insertIfAbsent` adds the
    * format and the storage's initial columns; `selectKeys` takes program, scenario, user and a JSON array of variable IDs; `lockDeleted`/`delete` take program, user and the two optional filters of [[HistorySql.delete]].
    */
  final case class ContextTableSql(insertIfAbsent: String, lockRow: String, selectKeys: String,
                                   lockDeleted: String, delete: String)

  /** Program, scenario, user and variable: the unique identity of a context row. */
  def identity(context: SyncContext): Seq[String] =
    Seq(context.programId, context.scenarioId, context.userId, context.keyForSerialisation)

  /** Bound to `JSON_CONTAINS(?, JSON_QUOTE(variable_id))`, which matches with the column's binary collation. */
  private def jsonArray(keys: Seq[String]): String = ujson.write(ujson.Arr.from(keys.map(ujson.Str(_))))
}
