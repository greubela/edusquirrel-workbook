package it.evadid.server.database.history

import it.evadid.server.account.{AccountRows, SignedTokens}
import it.evadid.server.database.MysqlTestDatabase
import it.evadid.server.database.schema.{DatabaseSchemaInspector, DatabaseSchemaSetup, DatabaseSqlScripts, SchemaValidation}

import it.evadid.sql.BackendDatabase
import it.evadid.workbook.abstractions.InteractionFormat.{TextInputWithLlmGradingAndScaffoldingFormat,
  TextInteractionFormat, LabeledCheckboxInteractionFormat, SqlCommandExerciseFormat}
import it.evadid.workbook.abstractions.FeedbackEntity.LlmEntity

import it.evadid.workbook.interactions.programming.state.{ProgrammingState, PseudoProgrammingState}

import it.evadid.core.datastructures.chat.{Message, MessengerModel}
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId, WorkbookContent}
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.util.io.serializer.DefaultSerializer
import it.evadid.core.util.io.serializer.DefaultSerializer.given
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.distribution.commandTypes.SQLCommands.*
import it.evadid.sql.DatabaseHistoryFormat
import it.evadid.sql.DatabaseHistoryFormat.*
import it.evadid.server.{BackendServer, TestPlayServerConfig}
import it.evadid.core.datastructures.user.{User, UserTokenInfo}
import it.evadid.distribution.command.ExecutionCommand
import it.evadid.distribution.formats.ExecutionClientResponse
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.util.zip.GZIPOutputStream
import java.net.URI
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import it.evadid.workbook.sync.model.InteractionHistoryJson
import it.evadid.workbook.history.events.*
import it.evadid.workbook.abstractions.{FeedbackEntity, InteractionFormat}
import it.evadid.workbook.abstractions.grading.{GradedState, GradingResult, GradingStatus, WorkbookInteractionGrader}
import it.evadid.workbook.abstractions.scaffolding.{ScaffoldingResult, ScaffoldingStatus}
import it.evadid.workbook.interactions.gpt.{TextInputLlmGrader, TextInputWithScaffoldingAndGrading}
import it.evadid.workbook.sync.{EventSyncStrategy, SyncContext, SyncSuccess, UpdateImportance, UsageContext}
import it.evadid.workbook.history.*
import it.evadid.util.logging.{BasicLogger, Logger}
import java.time.Instant
import scala.util.Using
import it.evadid.workbook.abstractions.InteractionFormat
import java.time.LocalDateTime
import munit.FunSuite
import upickle.default.*

class InteractionHistoryMysqlSpec extends FunSuite {
  private val format = TextInputWithLlmGradingAndScaffoldingFormat
  // The extreme event times the sortable timestamp text supports; Instant.MIN and MAX are open range bounds.
  private val earliestEvent = LocalDateTime.MIN.toInstant(java.time.ZoneOffset.UTC)
  private val latestEvent = LocalDateTime.MAX.toInstant(java.time.ZoneOffset.UTC)
  private type History = InteractionHistory[TextInputWithLlmGradingAndScaffoldingFormat.type]
  private val logger = BasicLogger()
  private val context = UsageContext("program", "scenario", "student")
  private val key = "answer_history"
  private val sync = context.toSyncContext(key)
  private val time = java.time.LocalDateTime.of(2026, 11, 9, 12, 13, 14, 123456789).toInstant(java.time.ZoneOffset.UTC)
  private val transcript = MessengerModel(List(Message("entity-specific transcript", MessengerModel.pAgent)))
  private def config = MysqlTestDatabase.config.withoutCredentials
  private def grader(index: Int) = TextInputLlmGrader(LanguageMapContentId("test/task"), None,
    TextInputWithScaffoldingAndGrading.ContentForLlmInteraction(LanguageMapContentId(s"test/criterion-$index"), Map.empty))
  private def history(value: String = "first", at: Instant = time): History = {
    val grades = (0 to 1).map { index =>
      GradingResult(grader(index), value, GradingStatus.Correct, Some(WorkbookContent(LanguageMap.universalMap[HumanLanguage]("regular grading feedback"))),
        Some(transcript), at.plusSeconds(1))
    }
    val scaffolding = ScaffoldingResult(value, ScaffoldingStatus.ScaffoldingFeedback(LanguageMap.universalMap("regular scaffolding feedback")),
      FeedbackEntity.LlmEntity, Some(transcript), at.plusSeconds(2))
    val result = InteractionHistory.empty(format).addState(InteractionState(value, UpdateImportance.MAJOR, at))
      .addGradings(grades).addScaffolding(scaffolding)
    // A fixture describes the same logical events each time it is requested.
    result.copy(events = InteractionEvents(result.events.values.map {
      case event: AnswerChangedEvent[format.type] => event.copy[format.type](eventId = fixtureId(s"answer/$value/$at"))
      case event: GradingCompletedEvent[format.type] => event.copy[format.type](eventId = fixtureId(s"grading/$value/$at/${event.grader.key}"))
      case event: ScaffoldingCompletedEvent[format.type] => event.copy[format.type](eventId = fixtureId(s"scaffolding/$value/$at"))
      case event => event
    }))
  }
  /** Validates the schema on every call, since tests change it between calls. */
  private def histories = HistoryDatabase(MysqlTestDatabase.config, SchemaValidation())
  private def storeVia(request: StoreToDbRequest, logger: Logger) = histories.run(request, logger)(_.store(request))
  private def storeAllVia(request: BulkStoreToDbRequest, logger: Logger) = histories.run(request, logger)(_.storeAll(request))
  private def fetchVia(request: FetchEventsFromDbRequest, logger: Logger) = histories.run(request, logger)(_.fetch(request))
  private def deleteVia(request: DeleteInDbRequest, logger: Logger) = histories.run(request, logger)(_.delete(request))
  private def fixtureId(value: String): EventId = EventId(java.util.UUID.nameUUIDFromBytes(value.getBytes(UTF_8)).toString)
  private def encoded(history: History): InteractionHistoryJson = InteractionHistoryJson.fromHistory(format, history)
  private def store(history: History, storage: DatabaseHistoryFormat = RelationalFormat): Unit =
    storeVia(StoreToDbRequest(sync, encoded(history), config, storage), logger)
  private def fetchRequest(storage: DatabaseHistoryFormat, keys: Seq[String] = Seq(key),
                           starting: Instant = Instant.MIN, until: Instant = Instant.MAX,
                           strategy: EventSyncStrategy = EventSyncStrategy.SYNC_EVERYTHING,
                           usage: UsageContext = context): FetchEventsFromDbRequest =
    FetchEventsFromDbRequest(usage, keys, starting, until, config, storage, strategy)
  /** The typed history of [[sync]] in a direct database read. */
  private def fetchedHistory(request: FetchEventsFromDbRequest) =
    fetchVia(request, logger).fetchedElements(sync).typedAs(format)
  private def fetch(storage: DatabaseHistoryFormat = RelationalFormat): Map[SyncContext, ujson.Value] =
    fetchVia(fetchRequest(storage, keys = Seq.empty), logger).fetchedElements.map((key, value) => key -> value.historyJson)
  private def scalar(sql: String): Long = MysqlTestDatabase.withConnection { connection =>
    Using.resource(connection.createStatement())(statement => Using.resource(statement.executeQuery(sql))(rows => { rows.next(); rows.getLong(1) }))
  }
  private def command[I: Writer](name: String, request: I): ExecutionCommand = ExecutionCommand(name, writeJs(request))
  private def storeCommand(request: StoreToDbRequest): ExecutionCommand = command(StoreToDbCommand.name, request)

  private def withHttpCommands(forwardedAddress: Option[String] = None, trustedProxy: String = "192.0.2.1")
                              (run: (ExecutionCommand => ExecutionClientResponse) => Unit): Unit = {
    val server = BackendServer.createServer(TestPlayServerConfig("play.http.forwarded.version" -> "x-forwarded",
      "play.http.forwarded.trustedProxies.0" -> trustedProxy))(BackendServer.routes(MysqlTestDatabase.serverConfig))
    val client = HttpClient.newHttpClient()
    val user = User("Sync test", context.userId, "sync-test@example.test")
    MysqlTestDatabase.withConnection { connection =>
      AccountRows(connection, logger)
        .insertUser(user, it.evadid.core.datastructures.user.UserConfig.defaults(isLocalAccount = false))
    }
    val token = SignedTokens(MysqlTestDatabase.serverConfig.tokenSecret).createToken(user)
    try run { command =>
      val compressed = new ByteArrayOutputStream()
      Using.resource(new GZIPOutputStream(compressed))(_.write(write(command).getBytes(UTF_8)))
      val builder = HttpRequest.newBuilder(URI.create(s"http://127.0.0.1:${server.httpPort.get}/executeCommand"))
        .header("Content-Type", "application/json").header("Content-Encoding", "gzip")
        .header(UserTokenInfo.SignedToken.cookieKey, write(token))
        .POST(HttpRequest.BodyPublishers.ofByteArray(compressed.toByteArray))
      forwardedAddress.foreach(address => builder.header("X-Forwarded-For", address))
      val response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
      assertEquals(response.statusCode(), 200)
      read[ExecutionClientResponse](response.body())
    } finally {
      client.close()
      server.stop()
    }
  }

  override def beforeEach(context: BeforeEach): Unit = MysqlTestDatabase.withConnection(MysqlTestDatabase.reset)
  override def afterAll(): Unit = MysqlTestDatabase.withConnection(MysqlTestDatabase.reset)


  Seq(BlobFormat, RelationalFormat).foreach { storage =>
    test(s"$storage bulk request stores multiple keys atomically, merges deltas and deduplicates retries") {
      val other = context.toSyncContext("other-key")
      val initial = BulkStoreToDbRequest(Vector(sync, other), Vector(encoded(history()), encoded(history("other"))), config, storage)
      val sent = history().events.ids ++ history("other").events.ids
      val first = storeAllVia(initial, logger)
      assertEquals((first.elementsAdded, first.elementsUnchanged), (sent, Set.empty[EventId]))
      assertEquals(read[History](fetch(storage)(sync)), history())
      assertEquals(read[History](fetch(storage)(other)), history("other"))
      val retry = storeAllVia(initial, logger)
      assertEquals((retry.elementsAdded, retry.elementsUnchanged), (Set.empty[EventId], sent), "a retry confirms the stored events")
      val delta = history("next", time.plusNanos(1))
      storeAllVia(initial.copy(syncContexts = Seq(sync), histories = Seq(encoded(delta))), logger)
      assertEquals(read[History](fetch(storage)(sync)), history().mergeWith(delta))
      val invalid = InteractionHistoryJson(format, """{"not": "a history"}""")
      val failed = initial.copy(histories = Seq(encoded(history("should roll back")), invalid))
      intercept[Exception](storeAllVia(failed, logger))
      assertEquals(read[History](fetch(storage)(sync)), history().mergeWith(delta))
    }
  }

  Seq(BlobFormat, RelationalFormat).foreach { storage =>
    test(s"$storage bulk histories retain independent InteractionFormats without workbook definitions") {
      val text = InteractionHistory.empty(TextInteractionFormat).addEvent(
        AnswerChangedEvent[TextInteractionFormat.type]("plain answer", time, UpdateImportance.MAJOR))
      val checkbox = InteractionHistory.empty(LabeledCheckboxInteractionFormat).addEvent(
        AnswerChangedEvent[LabeledCheckboxInteractionFormat.type](true, time, UpdateImportance.MAJOR))
      val contexts = Seq(sync, context.toSyncContext("unknown-text-id"), context.toSyncContext("unknown-checkbox-id"))
      val histories = Seq(encoded(history()), InteractionHistoryJson.fromHistory(TextInteractionFormat, text),
        InteractionHistoryJson.fromHistory(LabeledCheckboxInteractionFormat, checkbox))
      withHttpCommands() { send =>
        val request = BulkStoreToDbRequest(contexts, histories, BackendDatabase, storage)
        assert(send(command(bulkStoreToDbCommand.name, request)).result.isRight)
        val range = FetchEventsFromDbRequest(context, Seq.empty, Instant.MIN,
          Instant.MAX, BackendDatabase, storage, EventSyncStrategy.SYNC_EVERYTHING)
        val response = send(command(fetchEventsFromDbCommand.name, range))
        assert(response.result.isRight)
        val fetched = response.result.toOption.get.getAs[DbFetchResponse].fetchedElements
        assertEquals(fetched.keySet, contexts.toSet)
        assertEquals(fetched(contexts(0)).format, format)
        assertEquals(fetched(contexts(0)).typedAs(format), history())
        assertEquals(fetched(contexts(1)).format, TextInteractionFormat)
        assertEquals(fetched(contexts(1)).typedAs(TextInteractionFormat), text)
        assertEquals(fetched(contexts(2)).format, LabeledCheckboxInteractionFormat)
        assertEquals(fetched(contexts(2)).typedAs(LabeledCheckboxInteractionFormat), checkbox)
        intercept[IllegalArgumentException](fetched(contexts(1)).typedAs(LabeledCheckboxInteractionFormat))
      }
    }

    test(s"$storage rejects a payload that disagrees with its declared InteractionFormat and rolls back its batch") {
      val valid = encoded(history())
      val wrongFormat = valid.copy(format = LabeledCheckboxInteractionFormat)
      val request = BulkStoreToDbRequest(Seq(context.toSyncContext("a-valid"), context.toSyncContext("z-invalid")),
        Seq(valid, wrongFormat), config, storage)
      intercept[Exception](storeAllVia(request, logger))
      assertEquals(fetch(storage), Map.empty)
    }

    test(s"$storage replaces the record when the InteractionFormat changes, even with the same state schema") {
      val text = InteractionHistory.empty(TextInteractionFormat).addEvent(
        AnswerChangedEvent[TextInteractionFormat.type]("same JSON schema", time, UpdateImportance.MAJOR))
      val original = StoreToDbRequest(sync, InteractionHistoryJson.fromHistory(TextInteractionFormat, text), config, storage)
      storeVia(original, logger)
      // Both formats encode String/Unit/Unit; their identity must still remain distinct.
      val changed = original.copy(history = original.history.copy(format = SqlCommandExerciseFormat))
      changed.history.toTyped // The replacement payload is valid for its declared format.
      storeVia(changed, logger)
      val fetched = fetchVia(fetchRequest(storage), logger).fetchedElements(sync)
      assertEquals(fetched.format, SqlCommandExerciseFormat)
      assertEquals(fetched.typedAs(SqlCommandExerciseFormat).answerEvents.map(_.newState), Set("same JSON schema"))
    }
  }

  test("bulk HTTP storage authorizes every context before storing any histories") {
    withHttpCommands() { send =>
      val publicConfig = BackendDatabase
      Seq(BlobFormat, RelationalFormat).foreach { storage =>
        val legitimate = BulkStoreToDbRequest(Seq(sync, context.toSyncContext("other")),
          Seq(encoded(history()), encoded(history("other"))), publicConfig, storage)
        def sendBulk(request: BulkStoreToDbRequest) = send(command(bulkStoreToDbCommand.name, request))
        assert(sendBulk(legitimate).result.isRight)
        val forged = legitimate.copy(syncContexts = Seq(sync, sync.copy(userId = "another-user")),
          histories = Seq(encoded(history("must not be stored")), encoded(history("forged"))))
        assert(sendBulk(forged).result.isLeft)
        assertEquals(read[History](fetch(storage)(sync)), history())
      }
    }
  }

  test("relational events format round-trips current answers, multiple graders and scaffolding") {
    val saved = history()
    store(saved, DatabaseHistoryFormat.RelationalFormat)
    assertEquals(read[History](fetch()(sync)), saved)
    deleteVia(DeleteInDbRequest(context, Some(key), config, DatabaseHistoryFormat.RelationalFormat), logger)
    assertEquals(fetch(), Map.empty)
  }

  test("replayed event IDs are confirmed unchanged and different content under a stored ID is rejected in both layouts") {
    List(BlobFormat, RelationalFormat).foreach { storage =>
      val original = history()
      store(original, storage)
      val restored = read[History](fetch(storage)(sync))
      val replay = storeVia(StoreToDbRequest(sync, encoded(restored), config, storage), logger)
      assertEquals((replay.elementsAdded, replay.elementsUnchanged), (Set.empty[EventId], original.events.ids))
      assertEquals(read[History](fetch(storage)(sync)), original)
      val answer = original.answerEvents.collectFirst { case event: AnswerChangedEvent[format.type] => event }.get
      val revised = answer.copy[format.type](newState = "revised", timestamp = answer.timestamp.plusNanos(1))
      val delta = InteractionHistory(format, InteractionEvents(Set[InteractionEvent[format.type]](revised)))
      val rowId = if storage == RelationalFormat then Some(scalar("SELECT id FROM answer_event")) else None
      intercept[Exception](store(delta, storage))
      assertEquals(read[History](fetch(storage)(sync)), original, "the rejected request is rolled back")
      rowId.foreach { id =>
        assertEquals(scalar("SELECT COUNT(*) FROM answer_event"), 1L)
        assertEquals(scalar("SELECT id FROM answer_event"), id)
      }
      val removed = deleteVia(DeleteInDbRequest(context, Some(key), config, storage), logger)
      assertEquals(removed.elementsRemoved, Set(sync))
    }
  }

  test("nanosecond-distinct answers survive, retries retain IDs, and context IDs never enter payloads") {
    store(history())
    val answerId = scalar("SELECT id FROM answer_event")
    val syncId = scalar("SELECT id FROM sync_context_id")
    store(history())
    assertEquals(scalar("SELECT id FROM answer_event"), answerId)
    assertEquals(scalar("SELECT id FROM sync_context_id"), syncId)
    assertEquals(scalar("SELECT COUNT(*) FROM grading_event"), 2L)
    store(history("second", time.plusNanos(1)))
    val restored = read[History](fetch()(sync))
    assertEquals(restored.answerStates.map(_.timestamp), Set(time, time.plusNanos(1)))
    assertEquals(restored.latestAnswer.map(_.value), Some("second"))
    assertEquals(restored.gradingRecords.keySet, Set("first", "second").map(restored.referenceOf))
    assert(!fetch()(sync).render().contains("answer_id"))
    assert(!fetch()(sync).render().contains("sync_id"))
  }

  test("current gzip HTTP commands store, fetch, update feedback and delete in both formats") {
    withHttpCommands() { send =>
      List(BlobFormat, RelationalFormat).foreach { format =>
        val graded = history()
        val answerOnly = graded.copy(events = InteractionEvents(graded.answerEvents.map(event => event: InteractionEvent[TextInputWithLlmGradingAndScaffoldingFormat.type])))
        def save(value: History): Unit = {
          val response = send(storeCommand(StoreToDbRequest(sync, encoded(value), config, format)))
          assert(response.result.isRight, response.result.left.toOption.map(_.msg).getOrElse(""))
        }
        def load(): Map[SyncContext, ujson.Value] =
          send(command(fetchEventsFromDbCommand.name, fetchRequest(format))).throwIfContainsError.result.toOption.get.getAs[DbFetchResponse].fetchedElements.map((key, value) => key -> value.historyJson)
        save(answerOnly)
        assertEquals(read[History](load()(sync)), answerOnly)
        save(graded) // The answer is unchanged: only grading and scaffolding were added.
        save(graded) // Retry must not duplicate feedback rows.
        assertEquals(read[History](load()(sync)), graded)
        if format == RelationalFormat then {
          assertEquals(scalar("SELECT COUNT(*) FROM answer_event"), 1L)
          assertEquals(scalar("SELECT COUNT(*) FROM grading_event"), 2L)
          assertEquals(scalar("SELECT COUNT(*) FROM scaffolding_event"), 1L)
        }
        val rangeRequest = fetchRequest(format, starting = time.plusSeconds(1), until = time.plusSeconds(1))
        val ranged = send(command(fetchEventsFromDbCommand.name, rangeRequest)).throwIfContainsError
          .result.toOption.get.getAs[DbFetchResponse].fetchedElements(sync).typedAs(TextInputWithLlmGradingAndScaffoldingFormat)
        assertEquals(ranged.size, 2)
        assert(ranged.answerEvents.isEmpty)
        assert(send(command(fetchEventsFromDbCommand.name,
          rangeRequest.copy(usageContext = context.copy(userId = "another-user")))).result.isLeft)
        val deleted = send(command(clearValuesDbCommand.name, DeleteInDbRequest(context, Some(key), config, format)))
        assert(deleted.result.isRight)
        assertEquals(load(), Map.empty)
      }
    }
  }

  test("all-workbook reset deletes only the authenticated user's application histories in every format") {
    val second = context.copy(scenarioId = "second-workbook")
    val otherUser = context.copy(userId = "another-user")
    val otherProgram = context.copy(programId = "another-program")
    withHttpCommands() { send =>
      List(BlobFormat, RelationalFormat).foreach { format =>
        List(context, second, otherUser, otherProgram).foreach { usage =>
          storeVia(StoreToDbRequest(usage.toSyncContext(key), encoded(history()), config, format), logger)
        }
        def readAt(usage: UsageContext) = fetchVia(fetchRequest(format, keys = Seq.empty, usage = usage), logger).fetchedElements
        def erase(usage: UsageContext) = send(command(resetUserHistoriesDbCommand.name,
          DeleteInDbRequest(usage, None, config, format, allWorkbooks = true)))
        val missingScope = send(command(resetUserHistoriesDbCommand.name,
          DeleteInDbRequest(context, None, config, format)))
        assert(missingScope.result.isLeft, "the new reset command requires an explicit full scope")
        assert(readAt(context).nonEmpty)
        assert(erase(otherUser).result.isLeft, "a signed token cannot reset another account")
        def removed(response: ExecutionClientResponse) = response.throwIfContainsError.result.toOption.get.getAs[SyncSuccess[SyncContext]].elementsRemoved
        assertEquals(removed(erase(context)), Set(context.toSyncContext(key), second.toSyncContext(key)))
        assertEquals(readAt(context), Map.empty)
        assertEquals(readAt(second), Map.empty)
        assert(readAt(otherUser).nonEmpty)
        assert(readAt(otherProgram).nonEmpty)
        assertEquals(removed(erase(context)), Set.empty[SyncContext], "reset retries are idempotent")
      }
    }
  }

  Seq(BlobFormat, RelationalFormat).foreach { storage =>
    test(s"$storage stores annotation requests and results with their typed values and reads them back") {
      import it.evadid.vm.simulation.python.{ProgramLogEvent, ProgramLogKind, ProgramTrace}
      import it.evadid.workbook.abstractions.annotation.{AnnotationRecord, AnnotationStatus}
      import it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramTraceFormat
      val programs = InteractionFormat.ProgrammingExerciseFormat
      val program = ProgrammingState.fromRaw("print('学校')\n", it.evadid.core.datastructures.language.AppLanguage.Python)
      val trace = ProgramTrace(Vector(ProgramLogEvent(time, ProgramLogKind.Output, "学校\n"),
        ProgramLogEvent(time.plusNanos(1), ProgramLogKind.Call, "Turtle -> forward(100)")), 2, None)
      val stored = InteractionHistory.empty(programs).addState(InteractionState(program, UpdateImportance.MAJOR, time))
        .addAnnotationRequest(program, ProgramTraceFormat, time.plusSeconds(1))
        .addAnnotation(AnnotationRecord(InteractionFormat.referenceOf(programs, program), ProgramTraceFormat,
          AnnotationStatus.Stopped, trace, time.plusSeconds(2)))
      val annotated = context.toSyncContext("annotated")
      def save(): Unit = storeVia(StoreToDbRequest(annotated, InteractionHistoryJson.fromHistory(programs, stored), config, storage), logger)
      def load() = fetchVia(fetchRequest(storage, keys = Seq("annotated")), logger).fetchedElements(annotated).typedAs(programs)
      save()
      save() // A retry stores nothing twice.
      assertEquals(load(), stored)
      assertEquals(load().annotationForState(ProgramTraceFormat, program).map(_.isInstanceOf[it.evadid.workbook.abstractions.annotation.AnnotationState.Generated[?]]), Some(true))
      if storage == RelationalFormat then {
        assertEquals(scalar("SELECT COUNT(*) FROM annotation_event"), 2L)
        assertEquals(scalar("SELECT COUNT(*) FROM annotation_event WHERE annotation_format = 'ProgramTrace'"), 2L)
        assertEquals(scalar("SELECT COUNT(*) FROM answer_event"), 1L)
        // A row whose format column disagrees with its event is discarded; the other events still load.
        MysqlTestDatabase.withConnection(connection => Using.resource(connection.createStatement())(
          _.executeUpdate("UPDATE annotation_event SET annotation_format = 'Other' WHERE serialized_data->>'$.\"$type\"' = 'AnnotationRequestedEvent'")))
        val partial = load()
        assertEquals(partial.annotationEvents.size, 1)
        assertEquals(partial.answerEvents, stored.answerEvents)
        deleteVia(DeleteInDbRequest(context, Some("annotated"), config, storage), logger)
        assertEquals(scalar("SELECT COUNT(*) FROM annotation_event"), 0L, "annotations follow their context")
      }
    }
  }

  test("HTTP command logs persist trusted client IPv4 and IPv6 and reject untrusted forwarded addresses") {
    def latestAddress(table: String): Option[(String, String)] = MysqlTestDatabase.withConnection { connection =>
      Using.resource(connection.createStatement()) { statement =>
        Using.resource(statement.executeQuery(s"SELECT origin,ipAddress FROM `$table` ORDER BY id DESC LIMIT 1")) { rows =>
          Option.when(rows.next())(rows.getString(1) -> rows.getString(2))
        }
      }
    }
    // Logs are written in the background after the response; wait briefly for the expected row.
    @scala.annotation.tailrec
    def loggedAddress(table: String, expected: String, attempts: Int = 100): Option[(String, String)] =
      latestAddress(table) match {
        case found if found.contains(expected -> expected) || attempts == 0 => found
        case _ =>
          Thread.sleep(50)
          loggedAddress(table, expected, attempts - 1)
      }
    List(
      ("127.0.0.1", "198.51.100.42", "198.51.100.42"),
      ("127.0.0.1", "2001:db8::42", java.net.InetAddress.getByName("2001:db8::42").getHostAddress),
      ("192.0.2.1", "198.51.100.99", "127.0.0.1")
    ).foreach { (trusted, forwarded, expected) =>
      withHttpCommands(Some(forwarded), trusted) { send =>
        val fetch = command(fetchEventsFromDbCommand.name, fetchRequest(RelationalFormat, keys = Seq.empty))
        assert(send(fetch).result.isRight)
        assertEquals(loggedAddress("syncedLog", expected), Some(expected -> expected))
        // Unsupported commands still go through the ordinary command log and error envelope.
        assert(send(ExecutionCommand("ip-log-fixture", ujson.Obj())).result.isLeft)
        assertEquals(loggedAddress("commandLog", expected), Some(expected -> expected))
      }
    }
  }

  test("large cumulative gzip histories sync repeatedly over HTTP with the same context and different timestamps") {
    withHttpCommands() { send =>
      val first = InteractionState("x" * 350000, UpdateImportance.MAJOR, time)
      val second = InteractionState("second edit", UpdateImportance.MAJOR, time.plusSeconds(1))
      val initial = InteractionHistory.empty(format).addState(first)
      val cumulative = initial.addState(second)
      def request(value: History) = StoreToDbRequest(sync, encoded(value), config, RelationalFormat)
      def sendBounded(value: History): Unit = {
        val response = send(storeCommand(request(value)))
        assert(response.result.isRight)
        assert(response.additionalOutput.loggerOut.length < 16384)
        assert(!response.additionalOutput.loggerOut.contains("x" * 1000))
      }
      sendBounded(initial)
      val syncId = scalar("SELECT id FROM sync_context_id")
      sendBounded(cumulative)
      sendBounded(cumulative)
      assertEquals(scalar("SELECT id FROM sync_context_id"), syncId)
      assertEquals(scalar("SELECT COUNT(*) FROM answer_event"), 2L)
      assertEquals(read[History](fetch()(sync)).answerStates, cumulative.answerStates)
    }
  }

  test("database SQL and authentication failures return useful errors without preventing the next sync") {
    withHttpCommands() { send =>
      val credentials = MysqlTestDatabase.config
      val request = StoreToDbRequest(sync, encoded(history()), credentials, RelationalFormat)
      val invalid = request.copy(syncContext = context.toSyncContext("oversized-key-" + "x" * 300))
      val error = send(storeCommand(invalid)).result.left.toOption.get
      assert(error.msg.contains("column limits"))
      assert(error.msg.contains("SQLState=22001"))
      assert(error.msg.contains("errorCode=1406"))
      assert(error.cause.exists(_.msg.contains("SQLState=22001")))
      assert(!write(error).contains("Data truncation"))
      assertEquals(scalar("SELECT COUNT(*) FROM sync_context_id"), 0L)
      val auth = send(storeCommand(request.copy(databaseConfig = credentials.copy(password = "incorrect-test-password")))).result.left.toOption.get
      assert(auth.msg.contains("rejected the credentials"))
      assert(auth.msg.contains("SQLState=28000"))
      assert(!auth.msg.contains("incorrect-test-password"))
      assert(send(storeCommand(request)).result.isRight)
      assertEquals(read[History](fetch()(sync)), history())
    }
  }

  test("schema inspection and setup leave existing rows untouched and create nothing on conflict") {
    store(history())
    MysqlTestDatabase.withConnection { connection =>
      assert(DatabaseSchemaInspector.inspect(connection).valid)
      assert(!DatabaseSchemaSetup.setupIfEmpty(connection, logger).created)
      assertEquals(read[History](fetch()(sync)), history())
      MysqlTestDatabase.clearSchema(connection)
      Using.resource(connection.createStatement()) { statement =>
        statement.executeUpdate("CREATE TABLE user (id INT NOT NULL PRIMARY KEY, marker VARCHAR(20))")
        statement.executeUpdate("INSERT INTO user VALUES (1,'untouched')")
        val before = DatabaseSchemaInspector.inspect(connection)
        assert(before.conflicts.nonEmpty)
        val after = DatabaseSchemaSetup.setupIfEmpty(connection, logger)
        assertEquals(after.existingTables, Set("user"))
        assert(!after.created)
        Using.resource(statement.executeQuery("SELECT marker FROM user WHERE id=1")) { rows =>
          assert(rows.next()); assertEquals(rows.getString(1), "untouched")
        }
      }
    }
  }

  test("schema inspection detects collation changes and never repairs them") {
    MysqlTestDatabase.withConnection { connection =>
      Using.resource(connection.createStatement())(_.executeUpdate(
        "ALTER TABLE sync_context_id MODIFY program_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL"))
      val report = DatabaseSchemaInspector.inspect(connection)
      assert(report.conflicts.exists(_.contains("collation")), report.toString)
      assert(!DatabaseSchemaSetup.setupIfEmpty(connection, logger).created)
      assertEquals(DatabaseSchemaInspector.inspect(connection).conflicts, report.conflicts)
    }
  }

  test("schema inspection accepts BOOLEAN columns and rejects them stored as another integer type") {
    MysqlTestDatabase.withConnection { connection =>
      assertEquals(DatabaseSchemaInspector.inspect(connection).conflicts, Nil)
      Using.resource(connection.createStatement())(_.executeUpdate(
        "ALTER TABLE `user` MODIFY `mailVerified` TINYINT NOT NULL DEFAULT 0"))
      val report = DatabaseSchemaInspector.inspect(connection)
      assert(report.conflicts.exists(conflict => conflict.contains("mailVerified") && conflict.contains("type differs")), report.toString)
    }
  }

  test("the single setup script creates every required table in an empty database") {
    MysqlTestDatabase.withConnection { connection =>
      MysqlTestDatabase.clearSchema(connection)
      Using.resource(connection.createStatement()) { statement =>
        DatabaseSqlScripts.statements.foreach(sql => statement.executeUpdate(sql.toString))
      }
      val report = DatabaseSchemaInspector.inspect(connection)
      assertEquals(report.existingTables, (RelationalFormat.tables ++ BlobFormat.tables).map(_.name).toSet ++ Set("user", "loginTokens", "commandLog", "syncedLog", "feedbackLlmLog", "submissionLog"))
      assertEquals(report.conflicts, Nil)
      assert(!DatabaseSchemaSetup.setupIfEmpty(connection, logger).created)
    }
  }

  test("schema inspection rejects additional uniqueness that would change answer upsert semantics") {
    store(history())
    MysqlTestDatabase.withConnection { connection =>
      Using.resource(connection.createStatement())(_.executeUpdate("ALTER TABLE answer_event ADD UNIQUE KEY wrong_single_answer (sync_id)"))
      val report = DatabaseSchemaInspector.inspect(connection)
      assert(report.conflicts.exists(_.contains("unexpected uniqueness")), report.toString)
      assert(!DatabaseSchemaSetup.setupIfEmpty(connection, logger).created)
      intercept[IllegalArgumentException](fetch())
      assertEquals(scalar("SELECT COUNT(*) FROM answer_event"), 1L)
    }
  }

  test("simultaneous initializers create an empty database once and both observe a valid schema") {
    import scala.concurrent.{Await, ExecutionContext, Future}
    import scala.concurrent.duration.*
    given ExecutionContext = ExecutionContext.global
    MysqlTestDatabase.withConnection(MysqlTestDatabase.clearSchema)
    val ready = new java.util.concurrent.CountDownLatch(2)
    val attempts = List.fill(2)(Future {
      MysqlTestDatabase.withConnection { connection =>
        ready.countDown()
        assert(ready.await(5, java.util.concurrent.TimeUnit.SECONDS))
        DatabaseSchemaSetup.setupIfEmpty(connection, logger)
      }
    })
    val results = Await.result(Future.sequence(attempts), 20.seconds)
    assert(results.forall(_.valid), results.toString)
    assertEquals(results.count(_.created), 1)
  }

  test("context uniqueness preserves case and trailing spaces exactly like Scala strings") {
    val variants = List(context, context.copy(programId = "PROGRAM"), context.copy(programId = "program "))
    variants.foreach { usage =>
      val identity = usage.toSyncContext(key)
      storeVia(StoreToDbRequest(identity, encoded(history()), config, RelationalFormat), logger)
    }
    assertEquals(scalar("SELECT COUNT(*) FROM sync_context_id"), 3L)
    variants.foreach { usage =>
      val response = fetchVia(fetchRequest(RelationalFormat, keys = Seq.empty, usage = usage), logger)
      assertEquals(response.fetchedElements.keySet, Set(usage.toSyncContext(key)))
    }
  }

  for storage <- List(BlobFormat, RelationalFormat) do {
    test(s"$storage merges deltas idempotently and preserves events at identical timestamps") {
      val first = history()
      val second = history("second", time)
      store(first, storage)
      store(second, storage)
      store(first, storage)
      assertEquals(read[History](fetch(storage)(sync)), first.mergeWith(second))
    }

    test(s"$storage range reads retain feedback independently and preserve adjacent nanoseconds") {
      val first = history()
      store(first, storage)
      store(history("second", time.plusNanos(1)), storage)
      def range(from: Instant, until: Instant) = fetchedHistory(fetchRequest(storage, starting = from, until = until))
      assertEquals(range(time, time).events.values, first.answerEvents.map(event => event: InteractionEvent[format.type]))
      val feedbackTime = time.plusSeconds(1)
      val feedback = range(feedbackTime, feedbackTime)
      assertEquals(feedback.size, 2)
      assert(feedback.answerEvents.isEmpty)
      assertEquals(feedback.gradingRecords.keySet, Set(feedback.referenceOf("first")))
      assertEquals(range(time.minusNanos(1), time.minusNanos(1)).size, 0)
    }

    test(s"$storage replaces the earlier answers when an exercise changes its format") {
      store(history(), storage)
      val other = LabeledCheckboxInteractionFormat
      val booleanHistory = InteractionHistory.empty(other).addEvent(AnswerChangedEvent[other.type](true, time, UpdateImportance.MAJOR))
      storeVia(StoreToDbRequest(sync, InteractionHistoryJson.fromHistory(other, booleanHistory), config, storage), logger)
      assertEquals(fetchVia(fetchRequest(storage), logger).fetchedElements(sync).typedAs(other), booleanHistory)
    }

    test(s"$storage supports the complete Instant range") {
      val extremes = InteractionHistory.empty(format)
        .addEvent(AnswerChangedEvent[format.type]("minimum", earliestEvent, UpdateImportance.MAJOR))
        .addEvent(AnswerChangedEvent[format.type]("maximum", latestEvent, UpdateImportance.MAJOR))
      store(extremes, storage)
      assertEquals(fetchedHistory(fetchRequest(storage)), extremes)
    }
  }

  test("concurrent blob writers merge under a row lock without losing either delta") {
    import scala.concurrent.{Await, ExecutionContext, Future}
    import scala.concurrent.duration.*
    given ExecutionContext = ExecutionContext.global
    val deltas = (1 to 8).map(index => history(s"answer-$index", time.plusNanos(index)))
    Await.result(Future.traverse(deltas)(value => Future(store(value, BlobFormat))), 30.seconds)
    assertEquals(read[History](fetch(BlobFormat)(sync)), deltas.reduce(_.mergeWith(_)))
  }

  test("relational feedback-only deltas roundtrip without synthesizing answer edits") {
    val original = history()
    val delta = original.copy(events = InteractionEvents(original.events.values -- original.answerEvents))
    store(delta)
    assertEquals(scalar("SELECT COUNT(*) FROM answer_event"), 0L)
    assertEquals(read[History](fetch()(sync)), delta)
  }

  test("a relational write failure rolls back every event inserted by that request") {
    store(history())
    MysqlTestDatabase.withConnection { connection =>
      Using.resource(connection.createStatement())(_.executeUpdate(
        // Feedback rows refer to their answer, so the constraint rejects the answer's reference.
        s"ALTER TABLE grading_event ADD CONSTRAINT reject_fixture CHECK (LOCATE('${InteractionFormat.referenceOf(format, "reject-fixture").fingerprint}', CAST(serialized_data AS CHAR)) = 0)"))
    }
    intercept[java.sql.SQLException](store(history("reject-fixture", time.plus(java.time.Duration.ofDays(1)))))
    assertEquals(read[History](fetch()(sync)), history())
    assertEquals(scalar("SELECT COUNT(*) FROM answer_event"), 1L)
  }

  for stored <- Seq("not-an-ISO-timestamp", "2026-11-09T12:13:14.123456790Z", "2026-11-09T12:13:14.1234567890Z", "2026-11-09T12:13:14.123456789") do
    test(s"invalid timestamp_nano discards only its event and reports the reason: $stored") {
      val original = history()
      val healthy = history("healthy", time.plusSeconds(10))
      val combined = original.mergeWith(healthy)
      store(combined)
      val corruptEventId = original.answerEvents.head.eventId
      MysqlTestDatabase.withConnection { connection =>
        Using.resource(connection.prepareStatement("UPDATE answer_event SET timestamp_nano=? WHERE event_id=?")) { statement =>
          statement.setString(1, stored)
          statement.setString(2, corruptEventId.value)
          assertEquals(statement.executeUpdate(), 1)
        }
      }
      val readLogger = BasicLogger()
      val fetched = fetchVia(fetchRequest(RelationalFormat, keys = Seq.empty), readLogger)
      val expected = combined.copy(events = InteractionEvents(
        combined.events.values.filterNot(_.eventId == corruptEventId)))
      assertEquals(fetched.fetchedElements(sync).typedAs(format), expected)
      assert(readLogger.getOut().contains(s"Discarded the unreadable answer_event row $corruptEventId"))
      assert(readLogger.getOut().contains("timestamp_nano must match the serialized event"))
      assertEquals(scalar("SELECT COUNT(*) FROM answer_event"), 2L, "reading must not delete stored records")
    }

  test("relational timestamps use indexed ISO 8601 text with nine fractional digits") {
    val exactSecond = time.truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
    val oneNano = exactSecond.plusNanos(1)
    val sample = InteractionHistory.empty(format)
      .addEvent(AnswerChangedEvent[format.type]("second", exactSecond, UpdateImportance.MAJOR))
      .addEvent(AnswerChangedEvent[format.type]("one nanosecond", oneNano, UpdateImportance.MAJOR))
    store(sample)
    MysqlTestDatabase.withConnection { connection =>
      Using.resource(connection.createStatement()) { statement =>
        Using.resource(statement.executeQuery("SELECT timestamp_nano FROM answer_event ORDER BY timestamp_nano")) { rows =>
          assert(rows.next())
          assertEquals(rows.getString(1), "2026-11-09T12:13:14.000000000Z")
          assert(rows.next())
          assertEquals(rows.getString(1), "2026-11-09T12:13:14.000000001Z")
          assert(!rows.next())
        }
      }
    }
    assertEquals(fetchedHistory(fetchRequest(RelationalFormat, starting = oneNano, until = oneNano)).answerEvents.map(_.timestamp), Set(oneNano))
  }

  test("ISO signed and expanded years preserve chronological range semantics") {
    val timestamps = Seq(earliestEvent, java.time.LocalDateTime.of(-1, 1, 1, 0, 0).toInstant(java.time.ZoneOffset.UTC), java.time.LocalDateTime.of(0, 1, 1, 0, 0).toInstant(java.time.ZoneOffset.UTC),
      time, java.time.LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999999999).toInstant(java.time.ZoneOffset.UTC), java.time.LocalDateTime.of(10000, 1, 1, 0, 0).toInstant(java.time.ZoneOffset.UTC), latestEvent)
    val sample = timestamps.foldLeft(InteractionHistory.empty(format)) { (history, timestamp) =>
      history.addEvent(AnswerChangedEvent[format.type](timestamp.toString, timestamp, UpdateImportance.MAJOR))
    }
    store(sample)
    val ranges = Seq(time -> Instant.MAX, Instant.MIN -> time,
      java.time.LocalDateTime.of(0, 1, 1, 0, 0).toInstant(java.time.ZoneOffset.UTC) -> java.time.LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999999999).toInstant(java.time.ZoneOffset.UTC),
      java.time.LocalDateTime.of(10000, 1, 1, 0, 0).toInstant(java.time.ZoneOffset.UTC) -> Instant.MAX,
      Instant.MIN -> java.time.LocalDateTime.of(-1, 12, 31, 23, 59).toInstant(java.time.ZoneOffset.UTC), Instant.MIN -> Instant.MAX)
    ranges.foreach { (starting, until) =>
      assertEquals(fetchedHistory(fetchRequest(RelationalFormat, starting = starting, until = until)).answerEvents.map(_.timestamp),
        timestamps.filter(value => !value.isBefore(starting) && !value.isAfter(until)).toSet)
    }
  }

  test("an unreadable stored record is discarded while the other histories and events still load") {
    val other = context.toSyncContext("other_history")
    Seq(RelationalFormat, BlobFormat).foreach { storage =>
      MysqlTestDatabase.withConnection(MysqlTestDatabase.reset)
      store(history(), storage)
      storeVia(StoreToDbRequest(other, encoded(history("other")), config, storage), logger)
      MysqlTestDatabase.withConnection { connection =>
        Using.resource(connection.createStatement())(_.executeUpdate(
          if storage == BlobFormat then s"UPDATE blob_history SET history_json='{\"broken\": true}' WHERE variable_id='$key'"
          else s"UPDATE answer_event SET serialized_data='{\"broken\": true}' WHERE sync_id=(SELECT id FROM sync_context_id WHERE variable_id='$key')"))
      }
      val fetched = fetchVia(fetchRequest(storage, keys = Seq.empty), logger).fetchedElements
      assertEquals(fetched(other).typedAs(format).answerEvents, history("other").answerEvents, storage.toString)
      if storage == BlobFormat then assert(!fetched.contains(sync), "the unreadable blob is discarded")
      else {
        // Only the unreadable answer row is discarded; its gradings and scaffolding remain.
        val remaining = fetched(sync).typedAs(format).events.values
        assert(remaining.nonEmpty && remaining.forall(!_.isInstanceOf[AnswerChangedEvent[?]]), remaining.toString)
      }
    }
  }

  test("a history saved under an unknown format name is discarded, the others still load, and a write replaces it") {
    val other = context.toSyncContext("other_history")
    Seq(RelationalFormat -> "sync_context_id", BlobFormat -> "blob_history").foreach { (storage, table) =>
      MysqlTestDatabase.withConnection(MysqlTestDatabase.reset)
      store(history(), storage)
      storeVia(StoreToDbRequest(other, encoded(history("other")), config, storage), logger)
      MysqlTestDatabase.withConnection { connection =>
        Using.resource(connection.createStatement())(_.executeUpdate(s"UPDATE $table SET format='unknown-format' WHERE variable_id='$key'"))
      }
      val fetched = fetch(storage)
      assertEquals(fetched.keySet, Set(other), storage.toString)
      assertEquals(read[History](fetched(other)).answerEvents, history("other").answerEvents)
      // Writing to it replaces the record this version cannot read.
      val later = history("later", time.plus(java.time.Duration.ofDays(1)))
      store(later, storage)
      assertEquals(read[History](fetch(storage)(sync)), later, storage.toString)
    }
  }

  test("relational inclusive ranges preserve adjacent nanoseconds across midnight") {
    val endOfDay = time.atOffset(java.time.ZoneOffset.UTC).toLocalDate.atTime(23, 59, 59, 999999999).toInstant(java.time.ZoneOffset.UTC)
    val nextDay = endOfDay.plusNanos(1)
    val before = history("before midnight", endOfDay)
    val after = history("at midnight", nextDay)
    store(before)
    store(after)
    val request = fetchRequest(RelationalFormat, starting = endOfDay, until = nextDay)
    val fetched = fetchedHistory(request)
    assertEquals(fetched.answerEvents, before.answerEvents ++ after.answerEvents)
    assertEquals(fetched.events.values.size, 2)
    val exactBoundary = request.copy(starting = nextDay)
    val exact = fetchedHistory(exactBoundary)
    assertEquals(exact.answerEvents, after.answerEvents)
    assertEquals(exact.events.values.size, 1)
  }


  for storage <- List(BlobFormat, RelationalFormat) do
    test(s"$storage applies latest-event strategies before timestamp ranges") {
      store(history(), storage)
      store(history("newest", time.plus(java.time.Duration.ofDays(1))), storage)
      val request = fetchRequest(storage, starting = time, until = time.plusSeconds(2), strategy = EventSyncStrategy.KEEP_LAST)
      assertEquals(fetchedHistory(request).size, 0)
      val complete = request.copy(starting = Instant.MIN, until = Instant.MAX)
      val selected = fetchedHistory(complete)
      assertEquals(selected.size, 1)
      assertEquals(selected.events.values.map(selected.stateOf), Set(selected.referenceOf("newest")))
    }
  Seq(BlobFormat, RelationalFormat).foreach { storage =>
    test(s"$storage SYNC_MAJOR preserves pending feedback outside the answer window and ignores newer defaults") {
      val pending = ScaffoldingStartedEvent[format.type](InteractionFormat.referenceOf(format, "first"), time.plusSeconds(3), LlmEntity)
      val saved = history().addEvent(pending).addEvent(AnswerChangedEvent[format.type]("", time.plus(java.time.Duration.ofDays(1)), UpdateImportance.DEFAULT))
      store(saved, storage)
      val request = fetchRequest(storage, starting = pending.timestamp, until = pending.timestamp, strategy = EventSyncStrategy.SYNC_MAJOR)
      val received = fetchedHistory(request)
      assertEquals(received.events.values, Set(pending: InteractionEvent[format.type]))
    }
  }


  test("a validated schema is remembered per database, while a failed validation is repeated by the next request") {
    val schemas = SchemaValidation()
    val cached = HistoryDatabase(MysqlTestDatabase.config, schemas)
    val request = fetchRequest(RelationalFormat, keys = Seq.empty)
    assertEquals(cached.run(request, logger)(_.fetch(request)).fetchedElements, Map.empty)
    MysqlTestDatabase.withConnection { connection =>
      Using.resource(connection.createStatement())(_.executeUpdate("ALTER TABLE answer_event ADD UNIQUE KEY wrong_single_answer (sync_id)"))
    }
    assertEquals(cached.run(request, logger)(_.fetch(request)).fetchedElements, Map.empty, "validated once per server start")
    intercept[IllegalArgumentException](fetchVia(request, logger))
    val blob = fetchRequest(BlobFormat, keys = Seq.empty)
    MysqlTestDatabase.withConnection(connection => Using.resource(connection.createStatement())(_.executeUpdate("DROP TABLE blob_history")))
    intercept[IllegalArgumentException](cached.run(blob, logger)(_.fetch(blob)))
    MysqlTestDatabase.withConnection(MysqlTestDatabase.reset)
    assertEquals(cached.run(blob, logger)(_.fetch(blob)).fetchedElements, Map.empty, "a repaired schema becomes usable")
  }

  test("key-limited reads match variable IDs exactly, including JSON and LIKE metacharacters") {
    val keys = Seq("plain", "with \"quote\"", "per%cent_under", "back\\slash", "Plain", "plain ")
    Seq(BlobFormat, RelationalFormat).foreach { storage =>
      keys.foreach(key => storeVia(StoreToDbRequest(context.toSyncContext(key), encoded(history(key)), config, storage), logger))
      keys.foreach { key =>
        val fetched = fetchVia(fetchRequest(storage, keys = Seq(key)), logger).fetchedElements
        assertEquals(fetched.keySet, Set(context.toSyncContext(key)), s"$storage: $key")
      }
      assertEquals(fetchVia(fetchRequest(storage, keys = Seq("per_cent%under", "missing")), logger).fetchedElements, Map.empty)
      assertEquals(fetchVia(fetchRequest(storage, keys = keys.take(2)), logger).fetchedElements.keySet,
        keys.take(2).map(context.toSyncContext).toSet)
    }
  }

  /** A history the version deployed for the GdP course wrote (`GdpDeployedData`):
    * core's sample of every kind of program, with its runs, stored as that version stored it.
    */
  private object Deployed {
    type Program = InteractionFormat.ProgrammingExerciseFormat.type
    val format: Program = InteractionFormat.ProgrammingExerciseFormat
    private val text = Using.resource(scala.io.Source.fromResource("gdp-deployed/samples/ProgrammingExerciseFormat.json")(using scala.io.Codec.UTF8))(_.mkString)
    /** Each event as that version wrote it, with the event it reads as. */
    val events: Seq[(ujson.Value, InteractionEvent[Program])] = ujson.read(text)("historyJson")("events")("values").arr.toSeq
      .map(json => json -> InteractionFormat.codecsFor(format).eventSerializer.deserialize(json.render()))
    val ids: Set[EventId] = events.map(_._2.eventId).toSet

    /** Writes the history into `storage`'s tables directly, as the deployed server did. */
    def seed(storage: DatabaseHistoryFormat): Unit = MysqlTestDatabase.withConnection { connection =>
      def insert(sql: String, values: String*): Unit = Using.resource(connection.prepareStatement(sql)) { statement =>
        values.zipWithIndex.foreach((value, index) => statement.setString(index + 1, value))
        statement.executeUpdate()
      }
      val contextKey = HistorySql.identity(sync)
      storage match {
        case BlobFormat =>
          insert("INSERT INTO blob_history (program_id,scenario_id,user_id,variable_id,format,history_json) VALUES (?,?,?,?,?,?)",
            (contextKey ++ Seq(format.name, ujson.read(text)("historyJson").render()))*)
        case RelationalFormat =>
          insert("INSERT INTO sync_context_id (program_id,scenario_id,user_id,variable_id,format) VALUES (?,?,?,?,?)",
            (contextKey :+ format.name)*)
          val syncId = scalar("SELECT id FROM sync_context_id").toString
          events.foreach { (json, event) =>
            val row = Seq(syncId, event.eventId.value, DefaultSerializer.instantText(event.timestamp), json.render())
            event match {
              case _: AnswerChangedEvent[Program] =>
                insert("INSERT INTO answer_event (sync_id,event_id,timestamp_nano,serialized_data) VALUES (?,?,?,?)", row*)
              case _: GradingEvent[Program] =>
                insert("INSERT INTO grading_event (sync_id,event_id,timestamp_nano,serialized_data) VALUES (?,?,?,?)", row*)
              case _: ScaffoldingEvent[Program] =>
                insert("INSERT INTO scaffolding_event (sync_id,event_id,timestamp_nano,serialized_data) VALUES (?,?,?,?)", row*)
              case annotation: AnnotationEvent[Program] =>
                insert("INSERT INTO annotation_event (sync_id,event_id,timestamp_nano,serialized_data,annotation_format) VALUES (?,?,?,?,?)",
                  (row :+ annotation.format.name)*)
            }
          }
      }
    }

    /** Every stored event row's ID and JSON text; one row of the whole history for the blob layout. */
    def rows(storage: DatabaseHistoryFormat): Map[String, String] = MysqlTestDatabase.withConnection { connection =>
      val queries = storage match {
        case BlobFormat => Seq("SELECT variable_id,history_json FROM blob_history")
        case RelationalFormat => Seq("answer_event", "grading_event", "scaffolding_event", "annotation_event")
          .map(table => s"SELECT event_id,serialized_data FROM $table")
      }
      queries.flatMap(sql => Using.resource(connection.createStatement())(statement => Using.resource(statement.executeQuery(sql)) { rows =>
        Iterator.continually(rows.next()).takeWhile(identity).map(_ => rows.getString(1) -> rows.getString(2)).toList
      })).toMap
    }
  }

  Seq(BlobFormat, RelationalFormat).foreach { storage =>
    test(s"$storage: deployed GdP events read and stored again keep their rows, without duplicates") {
      Deployed.seed(storage)
      val seeded = Deployed.rows(storage)
      def read = fetchVia(fetchRequest(storage), logger).fetchedElements(sync).typedAs(Deployed.format)
      val deployed = read
      assertEquals(deployed.events.values, Deployed.events.map(_._2).toSet, "every deployed event reads")
      assert(deployed.answerEvents.exists(_.newState.isInstanceOf[PseudoProgrammingState]), "answers read as pseudo states")

      // The worst case: a client sends the deployed events back with a new answer, though it knows the server holds them.
      val answer = ProgrammingState.fromRaw("print(1)", Python)
      val changed = deployed.addState(InteractionState(answer, UpdateImportance.MAJOR, time))
      val added = changed.events.ids -- Deployed.ids
      assertEquals(added.size, 1)
      def storeChanged() = storeVia(StoreToDbRequest(sync, InteractionHistoryJson.fromHistory(Deployed.format, changed), config, storage), logger)
      val first = storeChanged()
      assertEquals(first.elementsAdded, added)
      assertEquals(first.elementsUnchanged, Deployed.ids, "the deployed events are confirmed, not written again")
      assertEquals(first.elementsChanged, Set.empty[EventId])
      val stored = Deployed.rows(storage)
      storage match {
        case RelationalFormat =>
          assertEquals(stored.keySet.map(EventId(_)), Deployed.ids ++ added, "one row per event")
          assertEquals(stored -- added.map(_.value), seeded, "the deployed rows keep their JSON")
        case BlobFormat =>
          assertEquals(stored.keySet, Set(key), "one row per exercise")
          val history = stored(key)
          assert(!history.contains("usesDependencies") && history.contains("GdpDeployedAnswer"),
            "the merged history is written in the current format")
      }
      assertEquals(read.events.values, changed.events.values, "the stored history reads as sent")

      val again = storeChanged()
      assertEquals(again.elementsAdded, Set.empty[EventId], "a replay adds nothing")
      assertEquals(again.elementsUnchanged, Deployed.ids ++ added)
      assertEquals(Deployed.rows(storage), stored)
    }
  }
}
