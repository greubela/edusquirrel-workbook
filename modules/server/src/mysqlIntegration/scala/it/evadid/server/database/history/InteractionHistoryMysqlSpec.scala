package it.evadid.server.database.history

import it.evadid.server.account.{AccountRows, SignedTokens}
import it.evadid.server.database.MysqlTestDatabase
import it.evadid.server.database.schema.{DatabaseSchemaInspector, DatabaseSchemaSetup, SchemaValidation}
import it.evadid.server.{BackendServer, TestPlayServerConfig}
import it.evadid.sql.{BackendDatabase, DatabaseHistoryFormat}
import it.evadid.sql.DatabaseHistoryFormat.*
import it.evadid.distribution.commandTypes.SQLCommands.*
import it.evadid.distribution.command.ExecutionCommand
import it.evadid.distribution.formats.ExecutionClientResponse
import it.evadid.core.datastructures.user.{User, UserTokenInfo}
import it.evadid.workbook.abstractions.InteractionFormat.{TextInputWithLlmGradingAndScaffoldingFormat, TextInteractionFormat}
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.abstractions.grading.{GradingResult, GradingStatus}
import it.evadid.workbook.abstractions.scaffolding.{ScaffoldingResult, ScaffoldingStatus}
import it.evadid.workbook.interactions.gpt.{TextInputLlmGrader, TextInputWithScaffoldingAndGrading}
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId}
import it.evadid.core.datastructures.chat.{Message, MessengerModel}
import it.evadid.workbook.history.*
import it.evadid.workbook.history.events.*
import it.evadid.workbook.sync.{EventSyncStrategy, SyncContext, SyncSuccess, UpdateImportance, UsageContext}
import it.evadid.workbook.sync.model.InteractionHistoryJson
import it.evadid.util.logging.{BasicLogger, Logger}
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Instant, LocalDateTime, ZoneOffset}
import java.util.zip.GZIPOutputStream
import scala.util.Using
import munit.FunSuite
import upickle.default.*

/** What the history storage needs MySQL itself for: the HTTP commands end to end, rollback, the text order of
  * timestamps, exact matching under the schema's collations, row locks and schema inspection. The statements each
  * layout sends and how it reads its rows are checked without a database in `HistoryStatementsSpec`.
  */
class InteractionHistoryMysqlSpec extends FunSuite {
  private val format = TextInputWithLlmGradingAndScaffoldingFormat
  private type History = InteractionHistory[format.type]
  private val logger = BasicLogger()
  private val context = UsageContext("program", "scenario", "student")
  private val key = "answer_history"
  private val sync = context.toSyncContext(key)
  private val time = LocalDateTime.of(2026, 11, 9, 12, 13, 14, 123456789).toInstant(ZoneOffset.UTC)
  private def utc(year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0, second: Int = 0, nano: Int = 0) =
    LocalDateTime.of(year, month, day, hour, minute, second, nano).toInstant(ZoneOffset.UTC)
  private def config = MysqlTestDatabase.config.withoutCredentials
  private def grader(index: Int) = TextInputLlmGrader(LanguageMapContentId("test/task"), None,
    TextInputWithScaffoldingAndGrading.ContentForLlmInteraction(LanguageMapContentId(s"test/criterion-$index"), Map.empty))
  private val transcript = MessengerModel(List(Message("transcript", MessengerModel.pAgent)))
  private def fixtureId(value: String): EventId = EventId(java.util.UUID.nameUUIDFromBytes(value.getBytes(UTF_8)).toString)

  /** An answer at `at` with two gradings one second and a scaffolding two seconds later, with IDs fixed by both. */
  private def history(value: String = "first", at: Instant = time): History = {
    val grades = (0 to 1).map(index => GradingResult(grader(index), value, GradingStatus.Correct, None, Some(transcript), at.plusSeconds(1)))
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
  private def answers(timestamps: Seq[Instant]): History = timestamps.foldLeft(InteractionHistory.empty(format))((history, at) =>
    history.addEvent(AnswerChangedEvent[format.type](at.toString, at, UpdateImportance.MAJOR)))

  private def histories = HistoryDatabase(MysqlTestDatabase.config, SchemaValidation())
  private def encoded(history: History): InteractionHistoryJson = InteractionHistoryJson.fromHistory(format, history)
  private def store(history: History, storage: DatabaseHistoryFormat = RelationalFormat, at: SyncContext = sync) = {
    val request = StoreToDbRequest(at, encoded(history), config, storage)
    histories.run(request, logger)(_.store(request))
  }
  private def fetchRequest(storage: DatabaseHistoryFormat, keys: Seq[String] = Seq.empty, starting: Instant = Instant.MIN,
                           until: Instant = Instant.MAX, usage: UsageContext = context) =
    FetchEventsFromDbRequest(usage, keys, starting, until, config, storage, EventSyncStrategy.SYNC_EVERYTHING)
  private def fetch(request: FetchEventsFromDbRequest, logger: Logger = logger): Map[SyncContext, InteractionHistoryJson] =
    histories.run(request, logger)(_.fetch(request)).fetchedElements
  private def scalar(sql: String): Long = MysqlTestDatabase.withConnection { connection =>
    Using.resource(connection.createStatement())(statement => Using.resource(statement.executeQuery(sql))(rows => { rows.next(); rows.getLong(1) }))
  }
  private def execute(sql: String): Unit =
    MysqlTestDatabase.withConnection(connection => Using.resource(connection.createStatement())(_.executeUpdate(sql)))
  private def command[I: Writer](name: String, request: I): ExecutionCommand = ExecutionCommand(name, writeJs(request))

  override def beforeAll(): Unit = MysqlTestDatabase.withConnection(MysqlTestDatabase.reset)
  override def beforeEach(context: BeforeEach): Unit = MysqlTestDatabase.withConnection(MysqlTestDatabase.clearRows)
  override def afterAll(): Unit = MysqlTestDatabase.withConnection(MysqlTestDatabase.reset)

  test("gzip HTTP commands store, fetch and delete in both layouts; other accounts' contexts and unscoped resets are refused") {
    val server = BackendServer.createServer(TestPlayServerConfig())(BackendServer.routes(MysqlTestDatabase.serverConfig))
    val client = HttpClient.newHttpClient()
    val user = User("Sync test", context.userId, "sync-test@example.test")
    MysqlTestDatabase.withConnection(AccountRows(_, logger).insertUser(user, it.evadid.core.datastructures.user.UserConfig.defaults(isLocalAccount = false)))
    val token = SignedTokens(MysqlTestDatabase.serverConfig.tokenSecret).createToken(user)
    def send(command: ExecutionCommand): ExecutionClientResponse = {
      val compressed = new ByteArrayOutputStream()
      Using.resource(new GZIPOutputStream(compressed))(_.write(write(command).getBytes(UTF_8)))
      val request = HttpRequest.newBuilder(URI.create(s"http://127.0.0.1:${server.httpPort.get}/executeCommand"))
        .header("Content-Type", "application/json").header("Content-Encoding", "gzip")
        .header(UserTokenInfo.SignedToken.cookieKey, write(token))
        .POST(HttpRequest.BodyPublishers.ofByteArray(compressed.toByteArray)).build()
      val response = client.send(request, HttpResponse.BodyHandlers.ofString())
      assertEquals(response.statusCode(), 200)
      read[ExecutionClientResponse](response.body())
    }
    try List(BlobFormat, RelationalFormat).foreach { storage =>
      // An answer of another format, under a key no workbook defines.
      val text = InteractionHistory.empty(TextInteractionFormat)
        .addEvent(AnswerChangedEvent[TextInteractionFormat.type]("plain answer", time, UpdateImportance.MAJOR))
      val textContext = context.toSyncContext("unknown-text-id")
      val bulk = BulkStoreToDbRequest(Seq(sync, textContext),
        Seq(encoded(history()), InteractionHistoryJson.fromHistory(TextInteractionFormat, text)), BackendDatabase, storage)
      val stored = send(command(bulkStoreToDbCommand.name, bulk))
      assert(stored.result.isRight, stored.result.left.toOption.map(_.msg).getOrElse(""))
      val retry = send(command(bulkStoreToDbCommand.name, bulk)).throwIfContainsError.result.toOption.get.getAs[SyncSuccess[EventId]]
      assertEquals((retry.elementsAdded, retry.elementsUnchanged), (Set.empty[EventId], history().events.ids ++ text.events.ids))

      def load(usage: UsageContext = context) = send(command(fetchEventsFromDbCommand.name, fetchRequest(storage, usage = usage)))
      val fetched = load().throwIfContainsError.result.toOption.get.getAs[DbFetchResponse].fetchedElements
      assertEquals(fetched(sync).typedAs(format), history(), storage.toString)
      assertEquals(fetched(textContext).typedAs(TextInteractionFormat), text, storage.toString)
      assert(load(context.copy(userId = "another-user")).result.isLeft, "another account's histories are not read")

      val forged = bulk.copy(syncContexts = Seq(sync, sync.copy(userId = "another-user")),
        histories = Seq(encoded(history("must not be stored")), encoded(history("forged"))))
      assert(send(command(bulkStoreToDbCommand.name, forged)).result.isLeft)
      assertEquals(fetch(fetchRequest(storage))(sync).typedAs(format), history(), "nothing of a refused request is stored")

      assert(send(command(clearValuesDbCommand.name, DeleteInDbRequest(context, Some(textContext.keyForSerialisation), BackendDatabase, storage))).result.isRight)
      assertEquals(fetch(fetchRequest(storage)).keySet, Set(sync))

      val otherUser = context.copy(userId = "another-user")
      store(history(), storage, otherUser.toSyncContext(key))
      store(history(), storage, context.copy(scenarioId = "second-workbook").toSyncContext(key))
      def reset(usage: UsageContext, allWorkbooks: Boolean = true) =
        send(command(resetUserHistoriesDbCommand.name, DeleteInDbRequest(usage, None, BackendDatabase, storage, allWorkbooks)))
      assert(reset(context, allWorkbooks = false).result.isLeft, "a reset requires the explicit all-workbook scope")
      assert(reset(otherUser).result.isLeft, "a signed token cannot reset another account")
      assertEquals(reset(context).throwIfContainsError.result.toOption.get.getAs[SyncSuccess[SyncContext]].elementsRemoved,
        Set(sync, context.copy(scenarioId = "second-workbook").toSyncContext(key)))
      assertEquals(fetch(fetchRequest(storage)), Map.empty[SyncContext, InteractionHistoryJson])
      assertEquals(fetch(fetchRequest(storage, usage = otherUser)).keySet, Set(otherUser.toSyncContext(key)))
      // Events follow their context row through ON DELETE CASCADE.
      if storage == RelationalFormat then assertEquals(scalar("SELECT COUNT(*) FROM answer_event"), 1L)
    } finally {
      client.close()
      server.stop()
    }
  }

  test("a request that MySQL rejects midway rolls back the rows it already wrote, and the next request succeeds") {
    List(BlobFormat, RelationalFormat).foreach { storage =>
      // Contexts are locked in key order: the valid one is written before the oversized key fails.
      val request = BulkStoreToDbRequest(Seq(sync, context.toSyncContext("oversized-key-" + "x" * 300)),
        Seq(encoded(history()), encoded(history("other"))), config, storage)
      val error = intercept[java.sql.SQLException](histories.run(request, logger)(_.storeAll(request)))
      assert(error.getMessage.contains("column limits"), error.getMessage)
      assertEquals(fetch(fetchRequest(storage)), Map.empty[SyncContext, InteractionHistoryJson], storage.toString)
      store(history(), storage)
      assertEquals(fetch(fetchRequest(storage))(sync).typedAs(format), history())
    }
    assertEquals(scalar("SELECT COUNT(*) FROM sync_context_id"), 1L)
  }

  test("relational ranges are inclusive over the stored timestamp text: nanoseconds, midnight, signed and expanded years") {
    val exactSecond = time.truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
    val endOfDay = utc(2026, 11, 9, 23, 59, 59, 999999999)
    val timestamps = Seq(Instant.parse("-999999999-01-01T00:00:00Z"), utc(-1, 1, 1), utc(0, 1, 1), exactSecond,
      exactSecond.plusNanos(1), endOfDay, endOfDay.plusNanos(1), utc(9999, 12, 31, 23, 59, 59, 999999999), utc(10000, 1, 1),
      Instant.parse("+999999999-12-31T23:59:59.999999999Z"))
    store(answers(timestamps))
    val feedback = history("graded", time.plusSeconds(10))
    store(feedback)
    def range(starting: Instant, until: Instant) =
      fetch(fetchRequest(RelationalFormat, starting = starting, until = until))(sync).typedAs(format)
    assertEquals(scalar(s"SELECT COUNT(*) FROM answer_event WHERE timestamp_nano = '2026-11-09T12:13:14.000000001Z'"), 1L,
      "times are stored as nine-digit ISO 8601 text")
    Seq(time -> Instant.MAX, Instant.MIN -> time, utc(0, 1, 1) -> utc(9999, 12, 31, 23, 59, 59, 999999999),
      utc(10000, 1, 1) -> Instant.MAX, Instant.MIN -> utc(-1, 12, 31, 23, 59), exactSecond.plusNanos(1) -> exactSecond.plusNanos(1),
      endOfDay -> endOfDay.plusNanos(1), endOfDay.plusNanos(1) -> endOfDay.plusNanos(1), Instant.MIN -> Instant.MAX).foreach { (starting, until) =>
      val expected = (timestamps :+ feedback.answerEvents.head.timestamp).filter(at => !at.isBefore(starting) && !at.isAfter(until)).toSet
      assertEquals(range(starting, until).answerEvents.map(_.timestamp), expected, s"$starting to $until")
    }
    // Feedback is selected by its own time, without its answer.
    val graded = range(time.plusSeconds(11), time.plusSeconds(11))
    assertEquals((graded.size, graded.answerEvents.size), (2, 0))
  }

  test("variable IDs and contexts match exactly: case, trailing spaces, JSON and LIKE metacharacters") {
    val keys = Seq("plain", "with \"quote\"", "per%cent_under", "back\\slash", "Plain", "plain ")
    val programs = Seq(context, context.copy(programId = "PROGRAM"), context.copy(programId = "program "))
    Seq(BlobFormat, RelationalFormat).foreach { storage =>
      keys.foreach(key => store(history(key), storage, context.toSyncContext(key)))
      keys.foreach(key => assertEquals(fetch(fetchRequest(storage, keys = Seq(key))).keySet, Set(context.toSyncContext(key)), s"$storage: $key"))
      assertEquals(fetch(fetchRequest(storage, keys = Seq("per_cent%under", "missing"))), Map.empty[SyncContext, InteractionHistoryJson])
      programs.tail.foreach(usage => store(history(), storage, usage.toSyncContext(key)))
      programs.tail.foreach(usage => assertEquals(fetch(fetchRequest(storage, usage = usage)).keySet, Set(usage.toSyncContext(key)), s"$storage: $usage"))
    }
    assertEquals(scalar("SELECT COUNT(*) FROM sync_context_id"), (keys.size + programs.size - 1).toLong)
  }

  test("concurrent blob writers merge under a row lock without losing either delta") {
    import scala.concurrent.{Await, ExecutionContext, Future}
    import scala.concurrent.duration.*
    given ExecutionContext = ExecutionContext.global
    val deltas = (1 to 8).map(index => history(s"answer-$index", time.plusNanos(index)))
    Await.result(Future.traverse(deltas)(value => Future(store(value, BlobFormat))), 30.seconds)
    assertEquals(fetch(fetchRequest(BlobFormat))(sync).typedAs(format), deltas.reduce(_.mergeWith(_)))
  }

  test("setup leaves an existing database untouched and creates nothing on conflict") {
    store(history())
    MysqlTestDatabase.withConnection { connection =>
      try {
        assert(!DatabaseSchemaSetup.setupIfEmpty(connection, logger).created)
        assertEquals(fetch(fetchRequest(RelationalFormat))(sync).typedAs(format), history())
        MysqlTestDatabase.clearSchema(connection)
        Using.resource(connection.createStatement()) { statement =>
          statement.executeUpdate("CREATE TABLE user (id INT NOT NULL PRIMARY KEY, marker VARCHAR(20))")
          statement.executeUpdate("INSERT INTO user VALUES (1,'untouched')")
          assert(DatabaseSchemaInspector.inspect(connection).conflicts.nonEmpty)
          val after = DatabaseSchemaSetup.setupIfEmpty(connection, logger)
          assertEquals((after.existingTables, after.created), (Set("user"), false))
          Using.resource(statement.executeQuery("SELECT marker FROM user WHERE id=1")) { rows =>
            assert(rows.next()); assertEquals(rows.getString(1), "untouched")
          }
        }
      } finally MysqlTestDatabase.reset(connection)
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

  test("inspection reads collation, type and uniqueness changes from MySQL; a passed validation is remembered, a failed one repeated") {
    val schemas = SchemaValidation()
    val cached = HistoryDatabase(MysqlTestDatabase.config, schemas)
    val request = fetchRequest(RelationalFormat)
    assertEquals(cached.run(request, logger)(_.fetch(request)).fetchedElements, Map.empty[SyncContext, InteractionHistoryJson])
    try {
      execute("ALTER TABLE sync_context_id MODIFY program_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL")
      execute("ALTER TABLE `user` MODIFY `mailVerified` TINYINT NOT NULL DEFAULT 0")
      execute("ALTER TABLE answer_event ADD UNIQUE KEY wrong_single_answer (sync_id)")
      val report = MysqlTestDatabase.withConnection(DatabaseSchemaInspector.inspect(_))
      assert(report.conflicts.exists(_.contains("collation")), report.toString)
      assert(report.conflicts.exists(conflict => conflict.contains("mailVerified") && conflict.contains("type differs")), report.toString)
      assert(report.conflicts.exists(_.contains("unexpected uniqueness")), report.toString)
      assert(!MysqlTestDatabase.withConnection(DatabaseSchemaSetup.setupIfEmpty(_, logger)).created, "nothing is repaired")
      assertEquals(MysqlTestDatabase.withConnection(DatabaseSchemaInspector.inspect(_)).conflicts, report.conflicts)
      assertEquals(cached.run(request, logger)(_.fetch(request)).fetchedElements, Map.empty[SyncContext, InteractionHistoryJson],
        "validated once per server start")
      intercept[IllegalArgumentException](fetch(request))
      val blob = fetchRequest(BlobFormat)
      execute("DROP TABLE blob_history")
      intercept[IllegalArgumentException](cached.run(blob, logger)(_.fetch(blob)))
      MysqlTestDatabase.withConnection(MysqlTestDatabase.reset)
      assertEquals(cached.run(blob, logger)(_.fetch(blob)).fetchedElements, Map.empty[SyncContext, InteractionHistoryJson],
        "a repaired schema becomes usable")
    } finally MysqlTestDatabase.withConnection(MysqlTestDatabase.reset)
  }
}
