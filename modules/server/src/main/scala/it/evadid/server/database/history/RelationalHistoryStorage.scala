package it.evadid.server.database.history

import it.evadid.distribution.commandTypes.SQLCommands.*
import it.evadid.server.database.SqlStatements
import it.evadid.util.logging.Logger
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.core.datastructures.storage.remote.RemoteCursor
import it.evadid.workbook.sync.model.{HistoryInformation, InteractionHistoryJson}
import it.evadid.workbook.sync.{EventSyncStrategy, SyncContext, SyncSuccess}
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.*
import java.sql.Connection
import it.evadid.core.util.io.serializer.DefaultSerializer
import java.time.Instant
import scala.util.Try

/** One row per event, in a table per event kind; each event is independent of the others. */
class RelationalHistoryStorage(connection: Connection, logger: Logger) extends HistorySql(connection, logger) {

  import RelationalHistoryStorage.*

  protected val contextTable: HistorySql.ContextTableSql = sql

  def store(request: StoreToDbRequest): SyncSuccess[EventId] = transaction {
    val format = request.history.format
    val history = request.history.typedAs[format.type](format)
    val (sync, storedFormat) = lockedContextRow(request.syncContext, format, Nil)((row, _) => row.getLong("id") -> row.getString("format"))
    val holdsEvents = storedFormat != format.name && EventTable.values.exists(table => statements.query(table.anyEvent, sync)(_ => ()).nonEmpty)
    if holdsEvents then ignoredFormat(request.syncContext, format, storedFormat) else {
      if storedFormat != format.name then statements.update(updateFormat, format.name, sync)
      history.events.values.toList.map(event => storeEvent[format.type](sync, format)(event))
        .foldLeft(SyncSuccess.emptyNow[EventId]())(_.combine(_))
    }
  }

  /** Events are immutable: a stored equal event is confirmed unchanged, a different one under its ID is rejected. */
  private def storeEvent[F <: InteractionFormat](sync: Long, format: F)(event: InteractionEvent[F]): SyncSuccess[EventId] = {
    val table = EventTable.of(event)
    val codec = InteractionFormat.codecsFor(format).eventSerializer
    val eventId = event.eventId.value
    val existing = statements.query(table.selectEvent, sync, eventId)(_.getString(1)).headOption
    existing.foreach(saved => require(codec.deserialize(saved) == event, s"Event $eventId is immutable but was sent with different content"))
    if existing.isEmpty then statements.update(table.insertEvent,
      (Seq[SqlStatements.Value](sync, eventId, timestampText(event.timestamp), codec.serialize(event)) ++ annotationFormatOf(event)) *)
    SyncSuccess.immutable(Set(event.eventId), existing.map(_ => event.eventId).toSet, Set(event.eventId))
  }

  /** Each event's position is its row's ID in its table: the cursor holds the greatest ID of each table, so that an
    * event stored later is found whatever its time. A transaction that commits after a later one may be missed by a
    * cursor read in between; the next full comparison finds it.
    */
  protected def stored(keys: Set[SyncContext], strategy: EventSyncStrategy): Map[SyncContext, HistoryInformation.Stored] =
    contextRows(keys)(row => row.getLong("id") -> row.getString("format")).flatMap { case (key, (sync, name)) =>
      Try {
        val format = InteractionFormat.fromName(name)
        val rows = readEvents[format.type](sync, format)
        val history = InteractionHistoryJson.fromHistory(format, InteractionHistory(format, InteractionEvents(rows.map(_._2).toSet)))
          .selected(strategy)
        val maxima = EventTable.values.toSeq.map(table => rows.collect { case ((`table`, id), _) => id }.maxOption.getOrElse(0L))
        key -> HistoryInformation.Stored(history, Some(cursorOf(maxima)), from => {
          val reached = EventTable.values.toSeq.zip(positionsOf(from)).toMap
          rows.collect { case ((table, id), event) if id > reached(table) => event.eventId }.toSet
        })
      }.fold(error => {
        logger.logExceptionWarn(s"Discarded the unreadable history of ${key.keyForSerialisation}", error);
        None
      }, Some(_))
    }.toMap

  /** The readable events of a context with their tables and row IDs; an unreadable or inconsistent row is discarded and
    * reported, the other events still load.
    */
  private def readEvents[F <: InteractionFormat](sync: Long, format: F): Seq[((EventTable, Long), InteractionEvent[F])] =
    EventTable.values.toSeq.flatMap { table =>
      statements.query(table.selectAll, sync) { row =>
        val eventId = row.getString("event_id")
        Try(storedEvent(format, table.name, eventId, row.getString("timestamp_nano"), row.getString("serialized_data"),
          row.getString("annotation_format")))
          .fold(error => {
            logger.logExceptionWarn(s"Discarded the unreadable ${table.name} row $eventId", error);
            None
          },
            event => Some((table, row.getLong("id")) -> event))
      }.flatten
    }

  protected def deleteEvents(context: SyncContext, ids: Set[EventId]): Set[EventId] =
    lockedExistingRow(context)(_.getLong("id")).fold(Set.empty[EventId])(sync =>
      ids.filter(id => EventTable.values.map(table => statements.update(table.deleteEvent, sync, id.value)).sum > 0))
}

object RelationalHistoryStorage {
  /** The event a row of the event table `table` holds, checked against the row's columns: its `event_id`, its
    * `timestamp_nano` as canonical text, its table and, of an annotation, its `annotation_format` (read only for
    * annotations). An unreadable or inconsistent row fails.
    */
  private[server] def storedEvent[F <: InteractionFormat](format: F, table: String, eventId: String, timestampNano: String,
      serializedData: String, annotationFormat: => String): InteractionEvent[F] = {
    val event = InteractionFormat.codecsFor(format).eventSerializer.deserialize(serializedData)
    require(eventId == event.eventId.value, "Stored event_id must match the serialized client eventId")
    require(timestampNano == timestampText(event.timestamp),
      "timestamp_nano must match the serialized event as canonical nine-digit ISO 8601 UTC text")
    require(table == EventTable.of(event).name, "Event stored in the wrong table")
    require(annotationFormatOf(event).forall(_ == annotationFormat), "annotation_format must name the serialized annotation's format")
    event
  }

  /** The `annotation_format` column of an annotation event; other events have none. */
  private def annotationFormatOf(event: InteractionEvent[?]): Option[String] = event match {
    case annotation: AnnotationEvent[?] => Some(annotation.format.name)
    case _ => None
  }

  // The canonical nine-digit text keeps ordinary dates lexicographically sortable.
  private def timestampText(value: Instant): String = DefaultSerializer.instantText(value)

  /** The greatest row ID of each event table, in [[EventTable]] order, as fixed-width text: a cursor read later has
    * no smaller ID, so its text is not smaller.
    */
  private def cursorOf(maxima: Seq[Long]): RemoteCursor = RemoteCursor(maxima.map(id => f"$id%020d").mkString(":"))

  private def positionsOf(cursor: RemoteCursor): Seq[Long] = {
    val positions = cursor.position.split(':').toSeq.map(_.toLong)
    require(positions.size == EventTable.values.length && positions.forall(_ >= 0), s"Not a cursor of this layout: ${cursor.position}")
    positions
  }

  private val updateFormat = "UPDATE sync_context_id SET format=? WHERE id=?"

  private val sql = HistorySql.ContextTableSql(
    insertIfAbsent = "INSERT INTO sync_context_id (program_id,scenario_id,user_id,variable_id,format) " +
      "VALUES (?,?,?,?,?) ON DUPLICATE KEY UPDATE id=id",
    lockRow = "SELECT id,format FROM sync_context_id WHERE program_id=? AND scenario_id=? AND user_id=? AND variable_id=? FOR UPDATE",
    selectKeys = "SELECT id,variable_id,format FROM sync_context_id " +
      "WHERE program_id=? AND scenario_id=? AND user_id=? AND JSON_CONTAINS(?, JSON_QUOTE(variable_id))",
    lockDeleted = "SELECT scenario_id,variable_id FROM sync_context_id " +
      "WHERE program_id=? AND user_id=? AND (?=1 OR scenario_id=?) AND (?=0 OR variable_id=?) FOR UPDATE",
    // Events follow their context through ON DELETE CASCADE.
    delete = "DELETE FROM sync_context_id WHERE program_id=? AND user_id=? AND (?=1 OR scenario_id=?) AND (?=0 OR variable_id=?)")

  /** The table of each event kind with its constant statements; `selectAll` and `anyEvent` take the sync ID,
    * `deleteEvent` the sync ID and an event ID.
    */
  private enum EventTable(val name: String, val selectEvent: String, val insertEvent: String, val selectAll: String,
      val anyEvent: String, val deleteEvent: String) {
    case Answer extends EventTable("answer_event",
      "SELECT serialized_data FROM answer_event WHERE sync_id=? AND event_id=?",
      "INSERT INTO answer_event (sync_id,event_id,timestamp_nano,serialized_data) VALUES (?,?,?,?)",
      "SELECT id,event_id,serialized_data,timestamp_nano FROM answer_event WHERE sync_id=?",
      "SELECT 1 FROM answer_event WHERE sync_id=? LIMIT 1",
      "DELETE FROM answer_event WHERE sync_id=? AND event_id=?")
    case Grading extends EventTable("grading_event",
      "SELECT serialized_data FROM grading_event WHERE sync_id=? AND event_id=?",
      "INSERT INTO grading_event (sync_id,event_id,timestamp_nano,serialized_data) VALUES (?,?,?,?)",
      "SELECT id,event_id,serialized_data,timestamp_nano FROM grading_event WHERE sync_id=?",
      "SELECT 1 FROM grading_event WHERE sync_id=? LIMIT 1",
      "DELETE FROM grading_event WHERE sync_id=? AND event_id=?")
    case Scaffolding extends EventTable("scaffolding_event",
      "SELECT serialized_data FROM scaffolding_event WHERE sync_id=? AND event_id=?",
      "INSERT INTO scaffolding_event (sync_id,event_id,timestamp_nano,serialized_data) VALUES (?,?,?,?)",
      "SELECT id,event_id,serialized_data,timestamp_nano FROM scaffolding_event WHERE sync_id=?",
      "SELECT 1 FROM scaffolding_event WHERE sync_id=? LIMIT 1",
      "DELETE FROM scaffolding_event WHERE sync_id=? AND event_id=?")
    case Annotation extends EventTable("annotation_event",
      "SELECT serialized_data FROM annotation_event WHERE sync_id=? AND event_id=?",
      "INSERT INTO annotation_event (sync_id,event_id,timestamp_nano,serialized_data,annotation_format) VALUES (?,?,?,?,?)",
      "SELECT id,event_id,serialized_data,timestamp_nano,annotation_format FROM annotation_event WHERE sync_id=?",
      "SELECT 1 FROM annotation_event WHERE sync_id=? LIMIT 1",
      "DELETE FROM annotation_event WHERE sync_id=? AND event_id=?")
  }

  private object EventTable {
    def of[F <: InteractionFormat](event: InteractionEvent[F]): EventTable = event match {
      case _: AnswerEvent[F] => Answer
      case _: GradingEvent[F] => Grading
      case _: ScaffoldingEvent[F] => Scaffolding
      case _: AnnotationEvent[F] => Annotation
    }
  }
}
