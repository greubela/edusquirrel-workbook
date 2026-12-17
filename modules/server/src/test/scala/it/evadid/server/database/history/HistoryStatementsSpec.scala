package it.evadid.server.database.history

import it.evadid.workbook.interactions.programming.GdpDeployedData
import it.evadid.core.datastructures.chat.{Message, MessengerModel}
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId, WorkbookContent}
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Python}
import it.evadid.core.datastructures.state.State
import it.evadid.distribution.commandTypes.SQLCommands.*
import it.evadid.sql.BackendDatabase
import it.evadid.sql.DatabaseHistoryFormat
import it.evadid.sql.DatabaseHistoryFormat.{BlobFormat, RelationalFormat}
import it.evadid.util.logging.BasicLogger
import it.evadid.workbook.abstractions.{FeedbackEntity, InteractionFormat}
import it.evadid.workbook.abstractions.InteractionFormat.{LabeledCheckboxInteractionFormat, TextInputWithLlmGradingAndScaffoldingFormat}
import it.evadid.workbook.abstractions.annotation.{AnnotationRecord, AnnotationStatus}
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.PyodideTraceFormat
import it.evadid.workbook.abstractions.grading.{GradingResult, GradingStatus}
import it.evadid.workbook.abstractions.scaffolding.{ScaffoldingResult, ScaffoldingStatus}
import it.evadid.workbook.history.*
import it.evadid.workbook.history.events.*
import it.evadid.workbook.interactions.gpt.{TextInputLlmGrader, TextInputWithScaffoldingAndGrading}
import it.evadid.vm.state.{ProgrammingState, PseudoProgrammingState}
import it.evadid.workbook.sync.{EventSyncStrategy, SyncContext, UpdateImportance, UsageContext}
import it.evadid.core.datastructures.storage.remote.{HistoryQuery, HistoryRequest, RemoteCursor}
import it.evadid.workbook.sync.model.{HistoryInformation, InteractionHistoryJson}
import it.evadid.vm.simulation.python.{ProgramLogEvent, ProgramLogKind, ProgramTrace}
import java.lang.reflect.{InvocationHandler, Method, Proxy}
import java.nio.charset.StandardCharsets.UTF_8
import java.sql.{Connection, PreparedStatement, ResultSet}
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
  private val format = TextInputWithLlmGradingAndScaffoldingFormat
  private type History = InteractionHistory[format.type]
  private val context = UsageContext("program", "scenario", "student")
  private val key = "answer_history"
  private val sync = context.toSyncContext(key)
  private val time = LocalDateTime.of(2026, 11, 9, 12, 13, 14, 123456789).toInstant(ZoneOffset.UTC)
  private val transcript = MessengerModel(List(Message("entity-specific transcript", MessengerModel.pAgent)))

  private def grader(index: Int) = TextInputLlmGrader(LanguageMapContentId("test/task"), None,
    TextInputWithScaffoldingAndGrading.ContentForLlmInteraction(LanguageMapContentId(s"test/criterion-$index"), Map.empty))

  private def fixtureId(value: String): EventId = EventId(UUID.nameUUIDFromBytes(value.getBytes(UTF_8)).toString)

  /** An answer with two gradings and a scaffolding, with IDs fixed by its value and time. */
  private def history(value: String = "first", at: Instant = time): History = {
    val grades = (0 to 1).map { index =>
      GradingResult(grader(index), value, GradingStatus.Correct, Some(WorkbookContent(LanguageMap.universalMap[HumanLanguage]("feedback"))),
        Some(transcript), at.plusSeconds(1))
    }
    val scaffolding = ScaffoldingResult(value, ScaffoldingStatus.ScaffoldingFeedback(LanguageMap.universalMap("scaffolding")),
      FeedbackEntity.LlmEntity, Some(transcript), at.plusSeconds(2))
    val result = InteractionHistory.empty(format).addState(InteractionState(value, UpdateImportance.MAJOR, at))
      .addGradings(grades).addScaffolding(scaffolding)
    result.copy(events = InteractionEvents(result.events.values.map {
      case event: AnswerChangedEvent[format.type] => event.copy[format.type](eventId = fixtureId(s"answer/$value/$at"))
      case event: GradingCompletedEvent[format.type] => event.copy[format.type](eventId = fixtureId(s"grading/$value/$at/${event.grader.key}"))
      case event: ScaffoldingCompletedEvent[format.type] => event.copy[format.type](eventId = fixtureId(s"scaffolding/$value/$at"))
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

  private type Row = Seq[(String, Any)]

  /** A connection answering each query with `rows(sql, values)` and recording what it is sent. */
  private final class Scripted(rows: PartialFunction[(String, Seq[Any]), Seq[Row]]) {
    val sent: State[Vector[Sent]] = State(Vector.empty)
    private val autoCommit = State(true)

    private def jdbc[A](api: Class[A])(call: (String, Array[Object]) => Object): A =
      Proxy.newProxyInstance(api.getClassLoader, Array(api), new InvocationHandler {
        override def invoke(proxy: Object, method: Method, args: Array[Object]): Object =
          if method.getName == "toString" then s"scripted ${api.getSimpleName}" else call(method.getName, Option(args).getOrElse(Array.empty))
      }).asInstanceOf[A]

    private def resultSet(rows: Seq[Row]): ResultSet = {
      val index = State(-1)

      def column(args: Array[Object]): Any = args(0) match {
        case name: String => rows(index.now()).find(_._1 == name).getOrElse(throw AssertionError(s"No column $name"))._2
        case position: Integer => rows(index.now())(position - 1)._2
      }

      jdbc(classOf[ResultSet]) { (name, args) =>
        name match {
          case "next" => Boolean.box(index.update(_ + 1).now() < rows.size)
          case "getString" => column(args).toString
          case "getLong" => Long.box(column(args).asInstanceOf[Long])
          case "close" => null
          case other => throw AssertionError(other)
        }
      }
    }

    private def statement(sql: String): PreparedStatement = {
      val bound = State(Map.empty[Int, Any])

      def execution: Sent = Sent(sql, bound.now().toSeq.sortBy(_._1).map(_._2))

      jdbc(classOf[PreparedStatement]) { (name, args) =>
        name match {
          case "setString" | "setLong" => bound.update(_ + (args(0).asInstanceOf[Integer].intValue -> args(1))); null
          case "executeUpdate" => sent.update(_ :+ execution); Int.box(1)
          case "executeQuery" =>
            val query = execution
            sent.update(_ :+ query)
            resultSet(rows.applyOrElse((query.sql, query.values), _ => Nil))
          case "close" => null
          case other => throw AssertionError(other)
        }
      }
    }

    val connection: Connection = jdbc(classOf[Connection]) { (name, args) =>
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
  private def relationalContext(storedFormat: String = format.name): PartialFunction[(String, Seq[Any]), Seq[Row]] = {
    case (sql, _) if sql.startsWith("SELECT id,format FROM sync_context_id") => Seq(Seq("id" -> 7L, "format" -> storedFormat))
  }

  /** The event rows of `history`, as the relational layout stores them, by table. */
  private def eventRows[F <: InteractionFormat](format: F, history: InteractionHistory[F]): Map[String, Seq[Row]] =
    history.events.values.toSeq.groupBy {
      case _: AnswerEvent[F] => "answer_event"
      case _: GradingEvent[F] => "grading_event"
      case _: ScaffoldingEvent[F] => "scaffolding_event"
      case _: AnnotationEvent[F] => "annotation_event"
    }.map((table, events) => table -> events.zipWithIndex.map { (event, index) =>
      Seq("id" -> (index + 1).toLong, "event_id" -> event.eventId.value, "serialized_data" -> eventJson(format, event),
        "timestamp_nano" -> DefaultSerializer.instantText(event.timestamp)) ++
        (event match {
          case annotation: AnnotationEvent[F] => Seq("annotation_format" -> annotation.format.name);
          case _ => Nil
        })
    })

  /** Answers a relational read of `history` and the per-event lookups of its stored events. */
  private def relationalStored[F <: InteractionFormat](format: F, history: InteractionHistory[F]): PartialFunction[(String, Seq[Any]), Seq[Row]] = {
    val rows = eventRows(format, history)
    {
      case (sql, _) if sql.startsWith("SELECT id,variable_id,format FROM sync_context_id") =>
        Seq(Seq("id" -> 7L, "variable_id" -> key, "format" -> format.name))
      case (sql, Seq(_, eventId)) if sql.startsWith("SELECT serialized_data FROM ") =>
        val table = sql.stripPrefix("SELECT serialized_data FROM ").takeWhile(_ != ' ')
        rows.getOrElse(table, Nil).filter(_.contains("event_id" -> eventId)).map(row => row.filter(_._1 == "serialized_data"))
      case (sql, _) if sql.startsWith("SELECT id,event_id,serialized_data,timestamp_nano") =>
        val table = sql.split(" FROM ")(1).takeWhile(_ != ' ')
        rows.getOrElse(table, Nil)
    }
  }

  private def blobStored(json: String, storedFormat: String = format.name): PartialFunction[(String, Seq[Any]), Seq[Row]] = {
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
    assertEquals(db.matching("INSERT INTO sync_context_id").map(_.values), Vector(identity(sync) :+ format.name))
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

  test("different content under a stored event ID is rejected and rolls the request back in both layouts") {
    val stored = history()
    val answer = stored.answerEvents.collectFirst { case event: AnswerChangedEvent[format.type] => event }.get
    val revised = InteractionHistory(format, InteractionEvents(Set[InteractionEvent[format.type]](
      answer.copy[format.type](newState = "revised", timestamp = answer.timestamp.plusNanos(1)))))
    Seq(Scripted(relationalContext().orElse(relationalStored(format, stored))) -> RelationalFormat,
      Scripted(blobStored(historyJson(format, stored))) -> BlobFormat).foreach { (db, layout) =>
      intercept[Exception](storage(layout, db).store(StoreToDbRequest(sync, encoded(revised), BackendDatabase, layout)))
      assertEquals(db.statements.filter(sent => sent.sql.startsWith("INSERT INTO answer_event") || sent.sql.startsWith("UPDATE")), Vector.empty, layout.toString)
      assertEquals(db.statements.last, Sent("ROLLBACK"), layout.toString)
    }
  }

  test("a blob store merges the locked history with the delta, deduplicating retried events") {
    val stored = history()
    val delta = history("next", time.plusNanos(1))
    val db = Scripted(blobStored(historyJson(format, stored)))
    val result = storage(BlobFormat, db).store(StoreToDbRequest(sync, encoded(stored.mergeWith(delta)), BackendDatabase, BlobFormat))
    assertEquals((result.elementsAdded, result.elementsUnchanged), (delta.events.ids, stored.events.ids))
    val empty = historyJson(format, InteractionHistory.empty(format))
    assertEquals(db.matching("INSERT INTO blob_history").map(_.values), Vector(identity(sync) ++ Seq(format.name, empty)))
    assertEquals(db.matching("SELECT format,history_json FROM blob_history").map(_.values), Vector(identity(sync)))
    assertEquals(db.matching("UPDATE blob_history").map(_.values),
      Vector(Seq(format.name, historyJson(format, stored.mergeWith(delta))) ++ identity(sync)))
  }

  test("a history under another format is ignored while its context holds events, and adopts the format once it holds none") {
    val checkbox = InteractionHistory.empty(LabeledCheckboxInteractionFormat)
      .addEvent(AnswerChangedEvent[LabeledCheckboxInteractionFormat.type](true, time, UpdateImportance.MAJOR))
    val request = StoreToDbRequest(sync, InteractionHistoryJson.fromHistory(LabeledCheckboxInteractionFormat, checkbox), BackendDatabase, RelationalFormat)
    val holding = Scripted(relationalContext().orElse { case (sql, _) if sql.startsWith("SELECT 1 FROM answer_event") => Seq(Seq("1" -> 1L)) })
    assertEquals(storage(RelationalFormat, holding).store(request).elementsStored, Set.empty[EventId])
    assertEquals(holding.statements.filter(sent => sent.sql.startsWith("INSERT INTO answer_event") || sent.sql.startsWith("UPDATE")), Vector.empty)
    val emptied = Scripted(relationalContext())
    assertEquals(storage(RelationalFormat, emptied).store(request).elementsAdded, checkbox.events.ids)
    assertEquals(emptied.matching("UPDATE sync_context_id").map(_.values), Vector(Seq(LabeledCheckboxInteractionFormat.name, 7L)))

    val blob = Scripted(blobStored(historyJson(format, history())))
    assertEquals(storage(BlobFormat, blob).store(request.copy(databaseFormat = BlobFormat)).elementsStored, Set.empty[EventId])
    assertEquals(blob.matching("UPDATE blob_history"), Vector.empty)
    val emptyBlob = Scripted(blobStored(historyJson(format, InteractionHistory.empty(format))))
    storage(BlobFormat, emptyBlob).store(request.copy(databaseFormat = BlobFormat))
    assertEquals(emptyBlob.matching("UPDATE blob_history").map(_.values.take(2)),
      Vector(Seq(LabeledCheckboxInteractionFormat.name, historyJson(LabeledCheckboxInteractionFormat, checkbox))))
  }

  test("a bulk store locks its contexts in a fixed order within one transaction, each under its own format") {
    val contexts = Seq(context.toSyncContext("z-text"), context.copy(scenarioId = "a-scenario").toSyncContext("b"), sync)
    val checkbox = InteractionHistory.empty(LabeledCheckboxInteractionFormat)
      .addEvent(AnswerChangedEvent[LabeledCheckboxInteractionFormat.type](true, time, UpdateImportance.MAJOR))
    val histories = Seq(encoded(history("z")), InteractionHistoryJson.fromHistory(LabeledCheckboxInteractionFormat, checkbox), encoded(history()))
    val db = Scripted { case (sql, values) if sql.startsWith("SELECT id,format FROM sync_context_id") =>
      Seq(Seq("id" -> 7L, "format" -> histories(contexts.map(identity).indexOf(values)).format.name))
    }
    storage(RelationalFormat, db).storeAll(BulkStoreToDbRequest(contexts, histories, BackendDatabase, RelationalFormat))
    val sorted = contexts.sortBy(c => (c.programId, c.scenarioId, c.userId, c.keyForSerialisation))
    assertEquals(db.matching("INSERT INTO sync_context_id").map(_.values),
      sorted.map(c => identity(c) :+ histories(contexts.indexOf(c)).format.name).toVector)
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
    val trace = ProgramTrace(Vector(ProgramLogEvent(time, ProgramLogKind.Output, "学校\n")), 1, None)
    val stored = InteractionHistory.empty(programs).addState(InteractionState(program, UpdateImportance.MAJOR, time))
      .addAnnotationRequest(program, PyodideTraceFormat, time.plusSeconds(1))
      .addAnnotation(AnnotationRecord(InteractionFormat.referenceOf(programs, program), PyodideTraceFormat,
        AnnotationStatus.Stopped, trace, time.plusSeconds(2)))
    val db = Scripted(relationalContext(programs.name))
    storage(RelationalFormat, db).store(StoreToDbRequest(sync, InteractionHistoryJson.fromHistory(programs, stored), BackendDatabase, RelationalFormat))
    val annotations = db.matching("INSERT INTO annotation_event")
    assertEquals(annotations.size, 2)
    assert(annotations.forall(_.values.last == PyodideTraceFormat.name), annotations.toString)
    // Read back, a row naming another format is discarded and the other events still load.
    val rows = eventRows(programs, stored)
    val tampered = rows.updated("annotation_event", rows("annotation_event").zipWithIndex.map((row, index) =>
      if index == 0 then row.map((column, value) => column -> (if column == "annotation_format" then "Other" else value)) else row))
    val reading = Scripted {
      case (sql, _) if sql.startsWith("SELECT id,variable_id,format") => Seq(Seq("id" -> 7L, "variable_id" -> key, "format" -> programs.name))
      case (sql, _) if sql.startsWith("SELECT id,event_id") => tampered.getOrElse(sql.split(" FROM ")(1).takeWhile(_ != ' '), Nil)
    }
    val read = readAll(storage(RelationalFormat, reading), RelationalFormat)(sync).typedAs(programs)
    assertEquals(read.annotationEvents.size, 1)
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
      case (sql, _) if sql.startsWith("SELECT id,variable_id,format") => Seq(Seq("id" -> 7L, "variable_id" -> key, "format" -> format.name))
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
        case (sql, _) if sql.startsWith("SELECT id,variable_id,format") => Seq(Seq("id" -> 7L, "variable_id" -> key, "format" -> format.name))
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
      Seq("variable_id" -> key, "format" -> format.name, "history_json" -> "{\"broken\": true}"),
      Seq("variable_id" -> "unknown", "format" -> "unknown-format", "history_json" -> good),
      Seq("variable_id" -> "other_history", "format" -> format.name, "history_json" -> good))
    }
    val all = Set(sync, other, context.toSyncContext("unknown"))
    assertEquals(readAll(storage(BlobFormat, blob), BlobFormat, all).keySet, Set(other))

    val rows = eventRows(format, history())
    val relational = Scripted {
      case (sql, _) if sql.startsWith("SELECT id,variable_id,format") =>
        Seq(Seq("id" -> 7L, "variable_id" -> key, "format" -> format.name), Seq("id" -> 8L, "variable_id" -> "unknown", "format" -> "unknown-format"))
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
    assertEquals(blob.matching("UPDATE blob_history").map(_.values.take(2)), Vector(Seq(format.name,
      historyJson(format, stored.copy(events = stored.events.selecting(event => !removed(event.eventId)))))))
  }

  // --- Data the deployed GdP version wrote ------------------------------------------------------------------------

  /** core's sample of every kind of program, as the version deployed for the GdP course stored it. */
  private object Deployed {
    type Program = InteractionFormat.ProgrammingExerciseFormat.type
    val format: Program = InteractionFormat.ProgrammingExerciseFormat
    val text: String = Using.resource(Source.fromResource("gdp-deployed/samples/ProgrammingExerciseFormat.json")(using Codec.UTF8))(_.mkString)
    val events: Seq[(ujson.Value, InteractionEvent[Program])] = ujson.read(text)("historyJson")("events")("values").arr.toSeq
      .map(json => json -> InteractionFormat.codecsFor(format).eventSerializer.deserialize(json.render()))
    val ids: Set[EventId] = events.map(_._2.eventId).toSet

    /** The rows as that version wrote them: each event's JSON as it was written. */
    def relational: PartialFunction[(String, Seq[Any]), Seq[Row]] = {
      def table(event: InteractionEvent[Program]) = event match {
        case _: AnswerEvent[Program] => "answer_event"
        case _: GradingEvent[Program] => "grading_event"
        case _: ScaffoldingEvent[Program] => "scaffolding_event"
        case _: AnnotationEvent[Program] => "annotation_event"
      }

      def row(json: ujson.Value, event: InteractionEvent[Program]): Row =
        Seq("id" -> (events.indexWhere(_._2 == event) + 1).toLong, "event_id" -> event.eventId.value, "serialized_data" -> json.render(),
          "timestamp_nano" -> DefaultSerializer.instantText(event.timestamp)) ++
          (event match {
            case annotation: AnnotationEvent[Program] => Seq("annotation_format" -> annotation.format.name);
            case _ => Nil
          })
      {
        case (sql, _) if sql.startsWith("SELECT id,variable_id") || sql.startsWith("SELECT id,format") =>
          Seq(Seq("id" -> 7L, "variable_id" -> key, "format" -> format.name))
        case (sql, Seq(_, eventId)) if sql.startsWith("SELECT serialized_data FROM ") =>
          events.filter((_, event) => event.eventId.value == eventId).map((json, _) => Seq("serialized_data" -> json.render()))
        case (sql, _) if sql.startsWith("SELECT id,event_id") =>
          events.filter((_, event) => sql.contains(s"FROM ${table(event)} ")).map(row)
      }
    }
  }

  test("deployed GdP events read as pseudo states; stored back with a new answer, only that answer is written") {
    Seq(Scripted(Deployed.relational) -> RelationalFormat,
      Scripted(blobStored(ujson.read(Deployed.text)("historyJson").render(), Deployed.format.name)) -> BlobFormat).foreach { (db, layout) =>
      val deployed = readAll(storage(layout, db), layout)(sync).typedAs(Deployed.format)
      assertEquals(deployed.events.values, Deployed.events.map(_._2).toSet, s"$layout: every deployed event reads")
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
