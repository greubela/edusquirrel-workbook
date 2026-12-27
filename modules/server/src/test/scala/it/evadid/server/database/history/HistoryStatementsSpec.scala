package it.evadid.server.database.history

import it.evadid.workbook.interactions.programming.GdpDeployedData
import it.evadid.workbook.interactions.gpt.chat.{Message, MessengerModel}
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId}
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Python}
import it.evadid.core.datastructures.state.State
import it.evadid.workbook.sync.SQLCommands.*
import it.evadid.server.database.JdbcFakes.{Row, Rows, fake}
import it.evadid.workbook.sync.destination.BackendDatabase
import it.evadid.workbook.sync.destination.DatabaseHistoryFormat
import it.evadid.workbook.sync.destination.DatabaseHistoryFormat.{BlobFormat, RelationalFormat}
import it.evadid.core.util.logging.BasicLogger
import it.evadid.workbook.abstractions.{FeedbackEntity, InteractionFormat, ScaffolderReference}
import it.evadid.workbook.abstractions.InteractionFormat.{LabeledCheckboxInteractionFormat, TextInteractionFormat}
import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackRecord, FeedbackSource}
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.PyodideTraceFormat
import it.evadid.workbook.abstractions.grading.{Assessment, GradingResult, Verdict}
import it.evadid.workbook.abstractions.scaffolding.Hint
import it.evadid.workbook.history.*
import it.evadid.workbook.history.events.*
import it.evadid.workbook.interactions.gpt.TextInputLlmGrader
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.vm.state.{ProgrammingState, PseudoProgrammingState}
import it.evadid.workbook.sync.{EventSyncStrategy, SyncContext, UpdateImportance, UsageContext}
import it.evadid.workbook.sync.remote.{HistoryQuery, HistoryRequest, RemoteCursor}
import it.evadid.workbook.sync.model.{HistoryInformation, InteractionHistoryJson}
import it.evadid.vm.execution.{ProgramLog, ProgramLogEvent, ProgramLogKind, ProgramRunRecord, ProgramRunRequest}
import java.nio.charset.StandardCharsets.UTF_8
import java.sql.{Connection, PreparedStatement}
import java.time.{Instant, LocalDateTime, ZoneOffset}
import munit.FunSuite
import scala.util.Using
import it.evadid.core.util.io.serializer.DefaultSerializer
import java.util.UUID
import scala.io.{Codec, Source}

/** What both history layouts ask of the database: the statements and bound values they send and how they read the
  * rows they get back, against a scripted JDBC connection. `InteractionHistoryMysqlSpec` keeps the checks that need
  * MySQL itself (text ordering, collations, locks and rollback).
  */
class HistoryStatementsSpec extends FunSuite {
  private val format = TextInteractionFormat
  private type History = InteractionHistory[format.type]
  private val context = UsageContext("program", "scenario", "student")
  private val key = "answer_history"
  private val sync = context.toSyncContext(key)
  private val time = LocalDateTime.of(2026, 11, 9, 12, 13, 14, 123456789).toInstant(ZoneOffset.UTC)
  private val transcript = MessengerModel(List(Message("entity-specific transcript", MessengerModel.pAgent)))

  private def grader(index: Int) = TextInputLlmGrader(LanguageMapContentId("test/task"), None,
    TextInteraction.ContentForLlmInteraction(LanguageMapContentId(s"test/criterion-$index"), Map.empty))

  private def fixtureId(value: String): EventId = EventId(UUID.nameUUIDFromBytes(value.getBytes(UTF_8)).toString)

  /** An answer with two gradings and a scaffolding, with IDs fixed by its value and time. */
  private def history(value: String = "first", at: Instant = time): History = {
    val grades = (0 to 1).map { index =>
      GradingResult.completed(grader(index), value, Assessment(Verdict.Correct, LanguageMap.universalMap[HumanLanguage]("feedback"),
        Some(transcript)), at.plusSeconds(1))
    }
    val scaffolding = FeedbackRecord(InteractionFormat.hintSource(format, ScaffolderReference("tutor")), InteractionFormat.referenceOf(format, value),
      FeedbackOutcome.Completed(Hint(LanguageMap.universalMap[HumanLanguage]("scaffolding"), FeedbackEntity.LlmEntity, Some(it.evadid.workbook.abstractions.scaffolding.AdditionalInfoLlmScaffolding(transcript)))), at.plusSeconds(2))
    val result = InteractionHistory.empty(format).addState(InteractionState(value, UpdateImportance.MAJOR, at))
      .addGradings(grades).addFeedback(scaffolding)
    result.copy(events = InteractionEvents(result.events.values.map {
      case event: AnswerChangedEvent[format.type] => event.copy[format.type](eventId = fixtureId(s"answer/$value/$at"))
      case event: FeedbackEndedEvent[format.type] => event.copy[format.type](eventId = fixtureId(event.source match {
        case grading: FeedbackSource.Grading[?] => s"grading/$value/$at/${grading.grader.key}"
        case _ => s"scaffolding/$value/$at"
      }))
      case event => event
    }))
  }

  private def encoded(history: History): InteractionHistoryJson = InteractionHistoryJson.fromHistory(format, history)

  private def eventJson[F <: InteractionFormat](format: F, event: InteractionEvent[F]): String =
    InteractionFormat.codecsFor(format).eventSerializer.serialize(event)

  private def historyJson[F <: InteractionFormat](format: F, history: InteractionHistory[F]): String =
    InteractionFormat.codecsFor(format).historySerializer.serialize(history)

  // --- A scripted JDBC connection -------------------------------------------------------------------------------

  /** One statement as executed with its bound values, or a transaction step (`COMMIT`, `ROLLBACK`). */
  private final case class Sent(sql: String, values: Seq[Any] = Nil)

  /** A connection answering each query with `rows(sql, values)` and recording what it is sent. */
  private final class Scripted(rows: PartialFunction[(String, Seq[Any]), Seq[Row]]) {
    val sent: State[Vector[Sent]] = State(Vector.empty)
    private val autoCommit = State(true)

    private def statement(sql: String): PreparedStatement = {
      val bound = State(Map.empty[Int, Any])

      def execution: Sent = Sent(sql, bound.now().toSeq.sortBy(_._1).map(_._2))

      fake(classOf[PreparedStatement]) { (name, args) =>
        name match {
          case "setString" | "setLong" => bound.update(_ + (args(0).asInstanceOf[Integer].intValue -> args(1))); null
          case "executeUpdate" => sent.update(_ :+ execution); Int.box(1)
          case "executeQuery" =>
            val query = execution
            sent.update(_ :+ query)
            Rows(rows.applyOrElse((query.sql, query.values), _ => Nil)).resultSet
          case "close" => null
          case other => throw AssertionError(other)
        }
      }
    }

    val connection: Connection = fake(classOf[Connection]) { (name, args) =>
      name match {
        case "prepareStatement" => statement(args(0).asInstanceOf[String])
        case "getAutoCommit" => Boolean.box(autoCommit.now())
        case "setAutoCommit" => autoCommit.set(args(0).asInstanceOf[java.lang.Boolean].booleanValue); null
        case "getTransactionIsolation" => Int.box(Connection.TRANSACTION_READ_COMMITTED)
        case "setTransactionIsolation" => null
        case "commit" => sent.update(_ :+ Sent("COMMIT")); null
        case "rollback" => sent.update(_ :+ Sent("ROLLBACK")); null
        case other => throw AssertionError(other)
      }
    }

    def statements: Vector[Sent] = sent.now()

    def matching(prefix: String): Vector[Sent] = statements.filter(_.sql.startsWith(prefix))
  }

  private def storage(layout: DatabaseHistoryFormat, db: Scripted, logger: BasicLogger = BasicLogger()): HistorySql = layout match {
    case RelationalFormat => RelationalHistoryStorage(db.connection, logger)
    case BlobFormat => BlobHistoryStorage(db.connection, logger)
  }

  private def identity(context: SyncContext): Seq[Any] = HistorySql.identity(context)

  private def ask(store: HistorySql, layout: DatabaseHistoryFormat, queries: HistoryQuery[SyncContext]*): HistoryInformation =
    store.fetch(FetchHistoryInformationRequest(HistoryRequest(queries, Map.empty), EventSyncStrategy.SYNC_EVERYTHING, BackendDatabase, layout))

  /** Every event the storage holds for `keys`, read as a cache does: listed, then the content of those only reported. */
  private def readAll(store: HistorySql, layout: DatabaseHistoryFormat, keys: Set[SyncContext] = Set(sync)): Map[SyncContext, InteractionHistoryJson] = {
    val listed = ask(store, layout, HistoryQuery.AllKnown(keys))
    val all = listed.combine(ask(store, layout, HistoryQuery.Details(listed.metadataOnly.view.mapValues(_.map(_.eventId).toSet).toMap)))
    (all.historyOnlyLatest.keySet ++ all.full.keySet).map { key =>
      val parts = all.historyOnlyLatest.get(key).toSeq ++ all.full.get(key)
      val format = parts.head.format
      key -> InteractionHistoryJson.fromHistory(format, InteractionHistory(format, InteractionEvents(parts.flatMap(_.typedAs(format).events.values).toSet)))
    }.toMap
  }

  /** The relational context row of `sync` (id 7), stored with `storedFormat`. */
  private def relationalContext(storedFormat: String = format.persistedName): PartialFunction[(String, Seq[Any]), Seq[Row]] = {
    case (sql, _) if sql.startsWith("SELECT id,format FROM sync_context_id") => Seq(Seq("id" -> 7L, "format" -> storedFormat))
  }

  /** The table the relational layout stores `event` in. */
  private def tableOf(event: InteractionEvent[?]): String = EventKind.of(event) match {
    case EventKind.Answer => "answer_event"
    case EventKind.Grading => "grading_event"
    case EventKind.Scaffolding => "scaffolding_event"
    case EventKind.Annotation => "annotation_event"
  }

  /** The event rows of `history`, as the relational layout stores them, by table. */
  private def eventRows[F <: InteractionFormat](format: F, history: InteractionHistory[F]): Map[String, Seq[Row]] =
    history.events.values.toSeq.groupBy(tableOf).map((table, events) => table -> events.zipWithIndex.map { (event, index) =>
      Seq("id" -> (index + 1).toLong, "event_id" -> event.eventId.value, "serialized_data" -> eventJson(format, event),
        "timestamp_nano" -> DefaultSerializer.instantText(event.timestamp)) ++
        (event match {
          case sourced: SourcedFeedbackEvent[F] => sourced.source match {
            case FeedbackSource.Annotation(format) => Seq("annotation_format" -> format.persistedName)
            case _: (FeedbackSource.Hint[?] | FeedbackSource.Grading[?]) => Nil
          }
          case _ => Nil
        })
    })

  /** Answers a relational read of `history` and the per-event lookups of its stored events. */
  private def relationalStored[F <: InteractionFormat](format: F, history: InteractionHistory[F]): PartialFunction[(String, Seq[Any]), Seq[Row]] = {
    val rows = eventRows(format, history)
    {
      case (sql, _) if sql.startsWith("SELECT id,variable_id,format FROM sync_context_id") =>
        Seq(Seq("id" -> 7L, "variable_id" -> key, "format" -> format.persistedName))
      case (sql, Seq(_, eventId)) if sql.startsWith("SELECT serialized_data FROM ") =>
        val table = sql.stripPrefix("SELECT serialized_data FROM ").takeWhile(_ != ' ')
        rows.getOrElse(table, Nil).filter(_.contains("event_id" -> eventId)).map(row => row.filter(_._1 == "serialized_data"))
      case (sql, _) if sql.startsWith("SELECT id,event_id,serialized_data,timestamp_nano") =>
        val table = sql.split(" FROM ")(1).takeWhile(_ != ' ')
        rows.getOrElse(table, Nil)
    }
  }

  private def blobStored(json: String, storedFormat: String = format.persistedName): PartialFunction[(String, Seq[Any]), Seq[Row]] = {
    case (sql, _) if sql.startsWith("SELECT format,history_json FROM blob_history") =>
      Seq(Seq("format" -> storedFormat, "history_json" -> json))
    case (sql, _) if sql.startsWith("SELECT variable_id,format,history_json FROM blob_history") =>
      Seq(Seq("variable_id" -> key, "format" -> storedFormat, "history_json" -> json))
  }

  // --- Writing ---------------------------------------------------------------------------------------------------

  test("a relational store inserts the context once, locks it and inserts each new event with its canonical time, in one transaction") {
    val db = Scripted(relationalContext())
    val sent = history()
    val result = storage(RelationalFormat, db).store(StoreToDbRequest(sync, encoded(sent), BackendDatabase, RelationalFormat))
    assertEquals(result.elementsAdded, sent.events.ids)
    assertEquals(db.matching("INSERT INTO sync_context_id").map(_.values), Vector(identity(sync) :+ format.persistedName))
    assertEquals(db.matching("SELECT id,format FROM sync_context_id").map(_.values), Vector(identity(sync)))
    val inserted = db.statements.filter(_.sql.matches("INSERT INTO \\w+_event .*"))
    assertEquals(inserted.map(_.sql.split(' ')(2)).sorted, Vector("answer_event", "grading_event", "grading_event", "scaffolding_event"))
    val answer = sent.answerEvents.head
    assertEquals(db.matching("INSERT INTO answer_event").map(_.values),
      Vector(Seq(7L, answer.eventId.value, "2026-11-09T12:13:14.123456789Z", eventJson(format, answer))))
    // Context IDs stay in their columns: the stored JSON is the client's event.
    assert(inserted.forall(row => !row.values(3).toString.contains("sync_id")))
    assertEquals(db.statements.count(_ == Sent("COMMIT")), 1)
    assertEquals(db.statements.last, Sent("COMMIT"))
  }

  test("a relational store confirms stored equal events without writing; feedback alone writes no answer row") {
    val stored = history()
    val db = Scripted(relationalContext().orElse(relationalStored(format, stored)))
    val retry = storage(RelationalFormat, db).store(StoreToDbRequest(sync, encoded(stored), BackendDatabase, RelationalFormat))
    assertEquals((retry.elementsAdded, retry.elementsUnchanged), (Set.empty[EventId], stored.events.ids))
    assertEquals(db.statements.filter(_.sql.matches("INSERT INTO \\w+_event .*")), Vector.empty)

    val feedbackOnly = stored.copy(events = InteractionEvents(stored.events.values -- stored.answerEvents))
    val fresh = Scripted(relationalContext())
    storage(RelationalFormat, fresh).store(StoreToDbRequest(sync, encoded(feedbackOnly), BackendDatabase, RelationalFormat))
    assertEquals(fresh.matching("INSERT INTO answer_event"), Vector.empty)
    assertEquals(fresh.matching("INSERT INTO grading_event").size, 2)
  }

  test("an unreadable stored event is left out and reported in both layouts; the sent event of its ID takes its place") {
    val stored = history()
    val answer = stored.answerEvents.head
    val broken = ujson.Obj("eventId" -> answer.eventId.value, "$type" -> "NoSuchEvent")
    val blobJson = ujson.read(historyJson(format, stored))
    blobJson("events")("values") = ujson.Arr.from(blobJson("events")("values").arr.map(event =>
      if event("eventId").str == answer.eventId.value then broken else event))
    val relational = relationalStored(format, stored)
    Seq(Scripted(relationalContext().orElse {
      case (sql, Seq(_, eventId)) if sql.startsWith("SELECT serialized_data FROM answer_event") && eventId == answer.eventId.value => Seq(Seq("serialized_data" -> broken.render()))
    }.orElse(relational)) -> RelationalFormat, Scripted(blobStored(blobJson.render())) -> BlobFormat).foreach { (db, layout) =>
      val logger = BasicLogger()
      val result = storage(layout, db, logger).store(StoreToDbRequest(sync, encoded(stored), BackendDatabase, layout))
      assertEquals((result.elementsAdded, result.elementsUnchanged), (Set(answer.eventId), stored.events.ids - answer.eventId), layout.toString)
      assert(logger.getOut().contains("Left out an unreadable event of the history of"), logger.getOut())
      layout match {
        case RelationalFormat =>
          assertEquals(db.matching("DELETE FROM answer_event").map(_.values), Vector(Seq(7L, answer.eventId.value)))
          assertEquals(db.matching("INSERT INTO answer_event").map(_.values.take(2)), Vector(Seq(7L, answer.eventId.value)))
          assertEquals(db.statements.filter(_.sql.matches("INSERT INTO (grading|scaffolding)_event .*")), Vector.empty)
        case BlobFormat =>
          val written = db.matching("UPDATE blob_history").map(_.values(1).toString)
          assertEquals(written.map(json => InteractionHistoryJson(format, json).typedAs(format)), Vector(stored))
      }
    }
  }

  test("different content under a stored event ID leaves the stored history unchanged and is reported in both layouts") {
    val stored = history()
    val answer = stored.answerEvents.collectFirst { case event: AnswerChangedEvent[format.type] => event }.get
    val revised = InteractionHistory(format, InteractionEvents(Set[InteractionEvent[format.type]](
      answer.copy[format.type](newState = "revised", timestamp = answer.timestamp.plusNanos(1)))))
    Seq(Scripted(relationalContext().orElse(relationalStored(format, stored))) -> RelationalFormat,
      Scripted(blobStored(historyJson(format, stored))) -> BlobFormat).foreach { (db, layout) =>
      val logger = BasicLogger()
      val result = storage(layout, db, logger).store(StoreToDbRequest(sync, encoded(revised), BackendDatabase, layout))
      assertEquals(result.elementsStored, Set.empty[EventId], layout.toString)
      assertEquals(db.statements.filter(sent => sent.sql.startsWith("INSERT INTO answer_event") || sent.sql.startsWith("UPDATE")), Vector.empty, layout.toString)
      assert(logger.getOut().contains("it conflicts with the events to store"), logger.getOut())
    }
  }

  test("a blob store merges the locked history with the delta, deduplicating retried events") {
    val stored = history()
    val delta = history("next", time.plusNanos(1))
    val db = Scripted(blobStored(historyJson(format, stored)))
    val result = storage(BlobFormat, db).store(StoreToDbRequest(sync, encoded(stored.mergeWith(delta)), BackendDatabase, BlobFormat))
    assertEquals((result.elementsAdded, result.elementsUnchanged), (delta.events.ids, stored.events.ids))
    val empty = historyJson(format, InteractionHistory.empty(format))
    assertEquals(db.matching("INSERT INTO blob_history").map(_.values), Vector(identity(sync) ++ Seq(format.persistedName, empty)))
    assertEquals(db.matching("SELECT format,history_json FROM blob_history").map(_.values), Vector(identity(sync)))
    assertEquals(db.matching("UPDATE blob_history").map(_.values),
      Vector(Seq(format.persistedName, historyJson(format, stored.mergeWith(delta))) ++ identity(sync)))
  }

  test("a stored history of another format is replaced: its context takes the sent format, which the workbook element decides") {
    val checkbox = InteractionHistory.empty(LabeledCheckboxInteractionFormat)
      .addEvent(AnswerChangedEvent[LabeledCheckboxInteractionFormat.type](true, time, UpdateImportance.MAJOR))
    val request = StoreToDbRequest(sync, InteractionHistoryJson.fromHistory(LabeledCheckboxInteractionFormat, checkbox), BackendDatabase, RelationalFormat)
    val relational = Scripted(relationalContext())
    assertEquals(storage(RelationalFormat, relational).store(request).elementsAdded, checkbox.events.ids)
    assertEquals(relational.matching("UPDATE sync_context_id").map(_.values), Vector(Seq(LabeledCheckboxInteractionFormat.persistedName, 7L)))

    // The blob of the earlier format is replaced, not merged.
    val blob = Scripted(blobStored(historyJson(format, history())))
    assertEquals(storage(BlobFormat, blob).store(request.copy(databaseFormat = BlobFormat)).elementsAdded, checkbox.events.ids)
    assertEquals(blob.matching("UPDATE blob_history").map(_.values.take(2)),
      Vector(Seq(LabeledCheckboxInteractionFormat.persistedName, historyJson(LabeledCheckboxInteractionFormat, checkbox))))
  }

  test("a bulk store locks its contexts in a fixed order within one transaction, each under its own format") {
    val contexts = Seq(context.toSyncContext("z-text"), context.copy(scenarioId = "a-scenario").toSyncContext("b"), sync)
    val checkbox = InteractionHistory.empty(LabeledCheckboxInteractionFormat)
      .addEvent(AnswerChangedEvent[LabeledCheckboxInteractionFormat.type](true, time, UpdateImportance.MAJOR))
    val histories = Seq(encoded(history("z")), InteractionHistoryJson.fromHistory(LabeledCheckboxInteractionFormat, checkbox), encoded(history()))
    val db = Scripted { case (sql, values) if sql.startsWith("SELECT id,format FROM sync_context_id") =>
      Seq(Seq("id" -> 7L, "format" -> histories(contexts.map(identity).indexOf(values)).format.persistedName))
    }
    storage(RelationalFormat, db).storeAll(BulkStoreToDbRequest(contexts, histories, BackendDatabase, RelationalFormat))
    val sorted = contexts.sortBy(c => (c.programId, c.scenarioId, c.userId, c.keyForSerialisation))
    assertEquals(db.matching("INSERT INTO sync_context_id").map(_.values),
      sorted.map(c => identity(c) :+ histories(contexts.indexOf(c)).format.persistedName).toVector)
    assertEquals(db.statements.filter(sent => sent.sql == "COMMIT" || sent.sql == "ROLLBACK"), Vector(Sent("COMMIT")))
  }

  test("a payload that disagrees with its declared format fails its batch, which is rolled back and never committed") {
    val valid = encoded(history())
    val wrong = valid.copy(format = LabeledCheckboxInteractionFormat)
    Seq(RelationalFormat, BlobFormat).foreach { layout =>
      val db = Scripted(relationalContext().orElse(blobStored(historyJson(format, InteractionHistory.empty(format)))))
      val request = BulkStoreToDbRequest(Seq(context.toSyncContext("a-valid"), context.toSyncContext("z-invalid")),
        Seq(valid, wrong), BackendDatabase, layout)
      intercept[Exception](storage(layout, db).storeAll(request))
      // Nothing of the invalid entry is sent; the valid entry's writes are undone with the transaction.
      assert(db.statements.forall(!_.values.contains("z-invalid")), db.statements.toString)
      assertEquals(db.statements.filter(sent => sent.sql == "COMMIT" || sent.sql == "ROLLBACK"), Vector(Sent("ROLLBACK")), layout.toString)
    }
  }

  test("annotation requests and results are written with their annotation format") {
    val programs = InteractionFormat.ProgrammingExerciseFormat
    val program = ProgrammingState.fromRaw("print('学校')\n", Python)
    val trace = ProgramRunRecord.Console(ProgramRunRequest(), log = ProgramLog(Vector(ProgramLogEvent(time, ProgramLogKind.Output, "学校\n")), 1))
    val stored = InteractionHistory.empty(programs).addState(InteractionState(program, UpdateImportance.MAJOR, time))
      .addFeedbackRequest(FeedbackSource.Annotation(PyodideTraceFormat), program, time.plusSeconds(1))
      .addFeedback(FeedbackRecord(FeedbackSource.Annotation(PyodideTraceFormat), InteractionFormat.referenceOf(programs, program),
        FeedbackOutcome.Stopped(Some(trace)), time.plusSeconds(2)))
    val db = Scripted(relationalContext(programs.persistedName))
    storage(RelationalFormat, db).store(StoreToDbRequest(sync, InteractionHistoryJson.fromHistory(programs, stored), BackendDatabase, RelationalFormat))
    val annotations = db.matching("INSERT INTO annotation_event")
    assertEquals(annotations.size, 2)
    assert(annotations.forall(_.values.last == PyodideTraceFormat.persistedName), annotations.toString)
    // Read back, a row naming another format is discarded and the other events still load.
    val rows = eventRows(programs, stored)
    val tampered = rows.updated("annotation_event", rows("annotation_event").zipWithIndex.map((row, index) =>
      if index == 0 then row.map((column, value) => column -> (if column == "annotation_format" then "Other" else value)) else row))
    val reading = Scripted {
      case (sql, _) if sql.startsWith("SELECT id,variable_id,format") => Seq(Seq("id" -> 7L, "variable_id" -> key, "format" -> programs.persistedName))
      case (sql, _) if sql.startsWith("SELECT id,event_id") => tampered.getOrElse(sql.split(" FROM ")(1).takeWhile(_ != ' '), Nil)
    }
    val read = readAll(storage(RelationalFormat, reading), RelationalFormat)(sync).typedAs(programs)
    assertEquals(read.sourcedEvents.size, 1)
    assertEquals(read.answerEvents, stored.answerEvents)
  }

  // --- Reading and deleting --------------------------------------------------------------------------------------

  test("reads select exactly the named keys of each usage context as one JSON array") {
    val keys = Seq("plain", "with \"quote\"", "per%cent_under", "back\\slash")
    val other = context.copy(userId = "other").toSyncContext("x")
    Seq(RelationalFormat -> "sync_context_id", BlobFormat -> "blob_history").foreach { (layout, table) =>
      val db = Scripted(PartialFunction.empty)
      ask(storage(layout, db), layout, HistoryQuery.AllKnown(keys.map(context.toSyncContext).toSet + other))
      val reads = db.statements.filter(_.sql.contains(s"FROM $table"))
      assertEquals(reads.map(_.values.take(3)).toSet, Set[Seq[Any]](Seq("program", "scenario", "student"), Seq("program", "scenario", "other")), layout.toString)
      val named = reads.find(_.values(2) == "student").get.values(3).toString
      assertEquals(ujson.read(named).arr.map(_.str).toSet, keys.toSet)
      assert(reads.forall(_.sql.contains("JSON_CONTAINS(?, JSON_QUOTE(variable_id))")))
    }
  }

  test("relational reads position events by row ID: a poll returns the events stored after its cursor, whatever their time") {
    val older = history("older", time.minusSeconds(60))
    val stored = history()

    // The older answer was stored last: its rows have the greatest IDs.
    def rows(histories: History*) = histories.flatMap(h => eventRows(format, h).toSeq).groupMap(_._1)(_._2).map((table, parts) =>
      table -> parts.flatten.zipWithIndex.map((row, index) => row.map((c, v) => c -> (if c == "id" then (index + 1).toLong else v))))

    def db(histories: History*) = Scripted {
      case (sql, _) if sql.startsWith("SELECT id,variable_id,format") => Seq(Seq("id" -> 7L, "variable_id" -> key, "format" -> format.persistedName))
      case (sql, _) if sql.startsWith("SELECT id,event_id") => rows(histories *).getOrElse(sql.split(" FROM ")(1).takeWhile(_ != ' '), Nil)
    }

    val listed = ask(storage(RelationalFormat, db(stored)), RelationalFormat, HistoryQuery.AllKnown(Set(sync)))
    val polled = ask(storage(RelationalFormat, db(stored, older)), RelationalFormat, HistoryQuery.StoredSince(listed.cursors))
    assertEquals(polled.full(sync).eventIds, older.events.ids)
    assert(Ordering[RemoteCursor].gt(polled.cursors(sync), listed.cursors(sync)))
    val again = ask(storage(RelationalFormat, db(stored, older)), RelationalFormat, HistoryQuery.StoredSince(polled.cursors))
    assertEquals(again.full(sync).eventIds, Set.empty[EventId])
  }

  test("reading returns the stored history and never writes") {
    val stored = history().mergeWith(history("second", time.plusNanos(1)))
    Seq(Scripted(relationalStored(format, stored)) -> RelationalFormat, Scripted(blobStored(historyJson(format, stored))) -> BlobFormat)
      .foreach { (db, layout) =>
        val fetched = readAll(storage(layout, db), layout)
        assertEquals(fetched.keySet, Set(sync))
        assertEquals(fetched(sync).typedAs(format), stored, layout.toString)
        assert(!fetched(sync).historyJson.render().contains("sync_id"))
        assert(db.statements.forall(sent => sent.sql.startsWith("SELECT") || sent.sql == "COMMIT"), db.statements.toString)
      }
  }

  for stored <- Seq("not-an-ISO-timestamp", "2026-11-09T12:13:14.123456790Z", "2026-11-09T12:13:14.1234567890Z", "2026-11-09T12:13:14.123456789") do
    test(s"a row whose timestamp_nano disagrees with its event is discarded with the reason, the others load: $stored") {
      val combined = history().mergeWith(history("healthy", time.plusSeconds(10)))
      val corrupt = history().answerEvents.head.eventId
      val rows = eventRows(format, combined)
      val db = Scripted {
        case (sql, _) if sql.startsWith("SELECT id,variable_id,format") => Seq(Seq("id" -> 7L, "variable_id" -> key, "format" -> format.persistedName))
        case (sql, _) if sql.startsWith("SELECT id,event_id") =>
          rows.getOrElse(sql.split(" FROM ")(1).takeWhile(_ != ' '), Nil).map(row =>
            if row.contains("event_id" -> corrupt.value) then row.map((c, v) => c -> (if c == "timestamp_nano" then stored else v)) else row)
      }
      val logger = BasicLogger()
      val fetched = readAll(storage(RelationalFormat, db, logger), RelationalFormat)(sync).typedAs(format)
      assertEquals(fetched, combined.copy(events = InteractionEvents(combined.events.values.filterNot(_.eventId == corrupt))))
      assert(logger.getOut().contains(s"Discarded the unreadable answer_event row $corrupt"))
      assert(logger.getOut().contains("timestamp_nano must match the serialized event"))
    }

  test("an unreadable record or unknown format is discarded while the other histories load") {
    val other = context.toSyncContext("other_history")
    val good = historyJson(format, history("other"))
    val blob = Scripted { case (sql, _) if sql.startsWith("SELECT variable_id,format,history_json") => Seq(
      Seq("variable_id" -> key, "format" -> format.persistedName, "history_json" -> "{\"broken\": true}"),
      Seq("variable_id" -> "unknown", "format" -> "unknown-format", "history_json" -> good),
      Seq("variable_id" -> "other_history", "format" -> format.persistedName, "history_json" -> good))
    }
    val all = Set(sync, other, context.toSyncContext("unknown"))
    assertEquals(readAll(storage(BlobFormat, blob), BlobFormat, all).keySet, Set(other))

    val rows = eventRows(format, history())
    val relational = Scripted {
      case (sql, _) if sql.startsWith("SELECT id,variable_id,format") =>
        Seq(Seq("id" -> 7L, "variable_id" -> key, "format" -> format.persistedName), Seq("id" -> 8L, "variable_id" -> "unknown", "format" -> "unknown-format"))
      case (sql, Seq(7L, _*)) if sql.startsWith("SELECT id,event_id") =>
        val table = sql.split(" FROM ")(1).takeWhile(_ != ' ')
        rows.getOrElse(table, Nil).map(row => if table == "answer_event" then row.map((c, v) => c -> (if c == "serialized_data" then "{\"broken\": true}" else v)) else row)
    }
    val fetched = readAll(storage(RelationalFormat, relational), RelationalFormat, all)
    assertEquals(fetched.keySet, Set(sync))
    // Only the unreadable answer row is discarded; its gradings and scaffolding remain.
    val remaining = fetched(sync).typedAs(format).events.values
    assertEquals(remaining.size, 3)
    assert(remaining.forall(!_.isInstanceOf[AnswerChangedEvent[?]]))
  }

  test("deletes bind the user's program, the scope flag and the optional key, after locking the rows they remove") {
    Seq(RelationalFormat -> "sync_context_id", BlobFormat -> "blob_history").foreach { (layout, table) =>
      val db = Scripted { case (sql, _) if sql.startsWith(s"SELECT scenario_id,variable_id FROM $table") =>
        Seq(Seq("scenario_id" -> "scenario", "variable_id" -> key))
      }
      val one = storage(layout, db).delete(DeleteInDbRequest(context, Some(key), BackendDatabase, layout))
      assertEquals(one.elementsRemoved, Set(sync))
      val all = storage(layout, db).delete(DeleteInDbRequest(context, None, BackendDatabase, layout, allWorkbooks = true))
      assertEquals(all.elementsRemoved, Set(sync))
      assertEquals(db.matching(s"DELETE FROM $table").map(_.values), Vector(
        Seq("program", "student", 0L, "scenario", 1L, key), Seq("program", "student", 1L, "scenario", 0L, "")), layout.toString)
      assertEquals(db.matching(s"SELECT scenario_id").map(_.values), db.matching(s"DELETE FROM $table").map(_.values))
    }
  }

  test("deleting events by ID removes only the named events of the locked context, in both layouts") {
    val stored = history()
    val removed = stored.answerEvents.map(_.eventId)
    val request = DeleteHistoryEventsRequest(Map(sync -> (removed + fixtureId("never stored"))), BackendDatabase, RelationalFormat)
    val relational = Scripted(relationalContext())
    storage(RelationalFormat, relational).delete(request)
    assertEquals(relational.matching("DELETE FROM answer_event").map(_.values).toSet,
      (removed + fixtureId("never stored")).map(id => Seq[Any](7L, id.value)))
    val blob = Scripted(blobStored(historyJson(format, stored)))
    assertEquals(storage(BlobFormat, blob).delete(request.copy(databaseFormat = BlobFormat)).elementsRemoved, removed)
    assertEquals(blob.matching("UPDATE blob_history").map(_.values.take(2)), Vector(Seq(format.persistedName,
      historyJson(format, stored.copy(events = stored.events.selecting(event => !removed(event.eventId)))))))
  }

  // --- Data the deployed GdP version wrote ------------------------------------------------------------------------

  /** core's sample of every kind of program, as the version deployed for the GdP course stored it. Its runs and hints
    * are not read.
    */
  private object Deployed {
    type Program = InteractionFormat.ProgrammingExerciseFormat.type
    val format: Program = InteractionFormat.ProgrammingExerciseFormat
    val text: String = Using.resource(Source.fromResource("gdp-deployed/samples/ProgrammingExerciseFormat.json")(using Codec.UTF8))(_.mkString)
    /** Its events but its runs and hints, which are not read. */
    val events: Seq[(ujson.Value, InteractionEvent[Program])] = ujson.read(text)("historyJson")("events")("values").arr.toSeq
      .filterNot(json => Set("AnnotationRequestedEvent", "AnnotationGeneratedEvent", "ScaffoldingStartedEvent", "ScaffoldingCompletedEvent")(json("$type").str))
      .map(json => json -> InteractionFormat.codecsFor(format).eventSerializer.deserialize(json.render()))
    val ids: Set[EventId] = events.map(_._2.eventId).toSet

    /** The rows as that version wrote them: each event's JSON as it was written. */
    def relational: PartialFunction[(String, Seq[Any]), Seq[Row]] = {
      def table(event: InteractionEvent[Program]) = tableOf(event)

      def row(json: ujson.Value, event: InteractionEvent[Program]): Row =
        Seq("id" -> (events.indexWhere(_._2 == event) + 1).toLong, "event_id" -> event.eventId.value, "serialized_data" -> json.render(),
          "timestamp_nano" -> DefaultSerializer.instantText(event.timestamp)) ++
          (event match {
            case sourced: SourcedFeedbackEvent[Program] => sourced.source match {
              case FeedbackSource.Annotation(format) => Seq("annotation_format" -> format.persistedName)
              case _: (FeedbackSource.Hint[?] | FeedbackSource.Grading[?]) => Nil
            }
            case _ => Nil
          })
      {
        case (sql, _) if sql.startsWith("SELECT id,variable_id") || sql.startsWith("SELECT id,format") =>
          Seq(Seq("id" -> 7L, "variable_id" -> key, "format" -> format.persistedName))
        case (sql, Seq(_, eventId)) if sql.startsWith("SELECT serialized_data FROM ") =>
          events.filter((_, event) => event.eventId.value == eventId).map((json, _) => Seq("serialized_data" -> json.render()))
        case (sql, _) if sql.startsWith("SELECT id,event_id") =>
          events.filter((_, event) => sql.contains(s"FROM ${table(event)} ")).map(row)
      }
    }
  }

  test("deployed GdP events read as pseudo states; stored back with a new answer, only that answer is written") {
    Seq(Scripted(Deployed.relational) -> RelationalFormat,
      Scripted(blobStored(ujson.read(Deployed.text)("historyJson").render(), Deployed.format.persistedName)) -> BlobFormat).foreach { (db, layout) =>
      val deployed = readAll(storage(layout, db), layout)(sync).typedAs(Deployed.format)
      assertEquals(deployed.events.values, Deployed.events.map(_._2).toSet, s"$layout: every deployed event but the runs and hints reads")
      assert(deployed.answerEvents.exists(_.newState.isInstanceOf[PseudoProgrammingState]), "answers read as pseudo states")
      // The worst case: a client sends the deployed events back with a new answer.
      val changed = deployed.addState(InteractionState(ProgrammingState.fromRaw("print(1)", Python), UpdateImportance.MAJOR, time))
      val added = changed.events.ids -- Deployed.ids
      db.sent.set(Vector.empty)
      val stored = storage(layout, db).store(StoreToDbRequest(sync, InteractionHistoryJson.fromHistory(Deployed.format, changed), BackendDatabase, layout))
      assertEquals((stored.elementsAdded, stored.elementsUnchanged, stored.elementsChanged), (added, Deployed.ids, Set.empty[EventId]))
      layout match {
        case RelationalFormat =>
          assertEquals(db.statements.filter(_.sql.matches("INSERT INTO \\w+_event .*")).map(_.values(1)), added.map(_.value).toVector)
        case _ =>
          val written = db.matching("UPDATE blob_history").head.values(1).toString
          assert(!written.contains("usesDependencies") && written.contains("GdpDeployedAnswer"), "the merged history is written in the current format")
      }
    }
  }
}
