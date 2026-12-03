package it.evadid.server.database.history

import it.evadid.distribution.commandTypes.SQLCommands.*
import it.evadid.server.database.SqlStatements
import it.evadid.util.logging.Logger
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.sync.model.InteractionHistoryJson
import it.evadid.workbook.sync.{EventSyncStrategy, SyncSuccess}
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.*
import java.sql.Connection
import it.evadid.core.util.io.serializer.DefaultSerializer
import java.time.Instant

/** Each event is independent: feedback ranges do not require the answer to fall in the same range. */
class RelationalHistoryStorage(connection: Connection, logger: Logger) extends HistorySql(connection, logger) {
  import RelationalHistoryStorage.*

  protected val contextTable: HistorySql.ContextTableSql = sql

  def store(request: StoreToDbRequest): SyncSuccess[EventId] = transaction {
    val format = request.history.format
    val history = request.history.typedAs[format.type](format)
    val (sync, sameFormat) = lockedContextRow(request.syncContext, format, Nil)((row, same) => row.getLong("id") -> same)
    // The exercise changed its type: its earlier events belong to another exercise and are replaced.
    if !sameFormat then {
      EventTable.values.foreach(table => statements.update(table.deleteEvents, sync))
      statements.update(updateFormat, format.name, sync)
    }
    history.events.values.toList.map(event => storeEvent[format.type](sync, format)(event))
      .foldLeft(SyncSuccess.emptyNow[EventId]())(_.combine(_))
  }

  /** Events are immutable: a stored equal event is confirmed unchanged, a different one under its ID is rejected. */
  private def storeEvent[F <: InteractionFormat](sync: Long, format: F)(event: InteractionEvent[F]): SyncSuccess[EventId] = {
    val table = EventTable.of(event)
    val codec = InteractionFormat.codecsFor(format).eventSerializer
    val eventId = event.eventId.value
    val existing = statements.query(table.selectEvent, sync, eventId)(_.getString(1)).headOption
    existing.foreach(saved => require(codec.deserialize(saved) == event, s"Event $eventId is immutable but was sent with different content"))
    if existing.isEmpty then statements.update(table.insertEvent,
      (Seq[SqlStatements.Value](sync, eventId, timestampText(event.timestamp), codec.serialize(event)) ++ annotationFormatOf(event))*)
    SyncSuccess.immutable(Set(event.eventId), existing.map(_ => event.eventId).toSet, Set(event.eventId))
  }

  private def readHistory[F <: InteractionFormat](sync: Long, format: F, range: Option[(Instant, Instant)]): InteractionHistoryJson = {
    // ISO expanded positive years begin with '+', which sorts before four-digit years. Bounds outside 0000..9999 are
    // left to the precise typed filtering of [[readable]] rather than to an incorrect text order.
    val bounds = SqlStatements.optionalFilter(range.map(_._1).filter(fourDigitYear).map(timestampText)) ++
      SqlStatements.optionalFilter(range.map(_._2).filter(fourDigitYear).map(timestampText))
    // An unreadable or inconsistent event row is discarded and reported; the other events still load.
    val events = EventTable.values.toSeq.flatMap { table =>
      statements.query(table.selectRange, (sync +: bounds)*) { row =>
        val eventId = row.getString("event_id")
        scala.util.Try(storedEvent(format, table.name, eventId, row.getString("timestamp_nano"), row.getString("serialized_data"),
          row.getString("annotation_format")))
          .fold(error => { logger.logExceptionWarn(s"Discarded the unreadable ${table.name} row $eventId", error); None }, Some(_))
      }.flatten
    }.toSet
    InteractionHistoryJson.fromHistory(format, InteractionHistory(format, InteractionEvents(events)))
  }

  def fetch(request: FetchEventsFromDbRequest): DbFetchResponse = transaction {
    val range = request.strategy match {
      case EventSyncStrategy.SYNC_EVERYTHING | _: EventSyncStrategy.KeepImportance => Some(request.starting -> request.until)
      case _ => None
    }
    readable(request, contextRows(request.usageContext, request.keys)(row => row.getLong("id") -> row.getString("format"))) {
      (sync, name) =>
        val format = InteractionFormat.fromName(name)
        readHistory[format.type](sync, format, range)
    }
  }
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
  private val yearZero = Instant.parse("0000-01-01T00:00:00Z")
  private val yearTenThousand = Instant.parse("+10000-01-01T00:00:00Z")
  /** Range bounds outside years 0 to 9999, such as `Instant.MIN` and `MAX`, leave that side of the range open. */
  private def fourDigitYear(value: Instant): Boolean = !value.isBefore(yearZero) && value.isBefore(yearTenThousand)

  private val updateFormat = "UPDATE sync_context_id SET format=? WHERE id=?"

  private val sql = HistorySql.ContextTableSql(
    insertIfAbsent = "INSERT INTO sync_context_id (program_id,scenario_id,user_id,variable_id,format) " +
      "VALUES (?,?,?,?,?) ON DUPLICATE KEY UPDATE id=id",
    lockRow = "SELECT id,format FROM sync_context_id WHERE program_id=? AND scenario_id=? AND user_id=? AND variable_id=? FOR UPDATE",
    selectAll = "SELECT id,variable_id,format FROM sync_context_id WHERE program_id=? AND scenario_id=? AND user_id=?",
    selectKeys = "SELECT id,variable_id,format FROM sync_context_id " +
      "WHERE program_id=? AND scenario_id=? AND user_id=? AND JSON_CONTAINS(?, JSON_QUOTE(variable_id))",
    lockDeleted = "SELECT scenario_id,variable_id FROM sync_context_id " +
      "WHERE program_id=? AND user_id=? AND (?=1 OR scenario_id=?) AND (?=0 OR variable_id=?) FOR UPDATE",
    // Events follow their context through ON DELETE CASCADE.
    delete = "DELETE FROM sync_context_id WHERE program_id=? AND user_id=? AND (?=1 OR scenario_id=?) AND (?=0 OR variable_id=?)")

  /** The table of each event kind with its constant statements. `selectRange` takes the sync ID and two optional
    * bounds, the lower one also admitting expanded `+` years and the upper one excluding them.
    */
  private enum EventTable(val name: String, val selectEvent: String, val insertEvent: String, val selectRange: String,
                          val deleteEvents: String) {
    case Answer extends EventTable("answer_event",
      "SELECT serialized_data FROM answer_event WHERE sync_id=? AND event_id=?",
      "INSERT INTO answer_event (sync_id,event_id,timestamp_nano,serialized_data) VALUES (?,?,?,?)",
      "SELECT event_id,serialized_data,timestamp_nano FROM answer_event WHERE sync_id=? " +
        "AND (?=0 OR timestamp_nano>=? OR timestamp_nano LIKE '+%') AND (?=0 OR (timestamp_nano<=? AND timestamp_nano NOT LIKE '+%'))",
      "DELETE FROM answer_event WHERE sync_id=?")
    case Grading extends EventTable("grading_event",
      "SELECT serialized_data FROM grading_event WHERE sync_id=? AND event_id=?",
      "INSERT INTO grading_event (sync_id,event_id,timestamp_nano,serialized_data) VALUES (?,?,?,?)",
      "SELECT event_id,serialized_data,timestamp_nano FROM grading_event WHERE sync_id=? " +
        "AND (?=0 OR timestamp_nano>=? OR timestamp_nano LIKE '+%') AND (?=0 OR (timestamp_nano<=? AND timestamp_nano NOT LIKE '+%'))",
      "DELETE FROM grading_event WHERE sync_id=?")
    case Scaffolding extends EventTable("scaffolding_event",
      "SELECT serialized_data FROM scaffolding_event WHERE sync_id=? AND event_id=?",
      "INSERT INTO scaffolding_event (sync_id,event_id,timestamp_nano,serialized_data) VALUES (?,?,?,?)",
      "SELECT event_id,serialized_data,timestamp_nano FROM scaffolding_event WHERE sync_id=? " +
        "AND (?=0 OR timestamp_nano>=? OR timestamp_nano LIKE '+%') AND (?=0 OR (timestamp_nano<=? AND timestamp_nano NOT LIKE '+%'))",
      "DELETE FROM scaffolding_event WHERE sync_id=?")
    case Annotation extends EventTable("annotation_event",
      "SELECT serialized_data FROM annotation_event WHERE sync_id=? AND event_id=?",
      "INSERT INTO annotation_event (sync_id,event_id,timestamp_nano,serialized_data,annotation_format) VALUES (?,?,?,?,?)",
      "SELECT event_id,serialized_data,timestamp_nano,annotation_format FROM annotation_event WHERE sync_id=? " +
        "AND (?=0 OR timestamp_nano>=? OR timestamp_nano LIKE '+%') AND (?=0 OR (timestamp_nano<=? AND timestamp_nano NOT LIKE '+%'))",
      "DELETE FROM annotation_event WHERE sync_id=?")
  }

  private object EventTable {
    def of[F <: InteractionFormat](event: InteractionEvent[F]): EventTable = event match {
      case _: AnswerChangedEvent[F] => Answer
      case _: GradingEvent[F] => Grading
      case _: ScaffoldingEvent[F] => Scaffolding
      case _: AnnotationEvent[F] => Annotation
    }
  }
}
