package it.evadid.server.database.history

import it.evadid.core.util.TestResults.orFail
import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.sync.Application
import it.evadid.workbook.session.user.UserId

import it.evadid.server.account.{AccountRows, SignedTokens}
import it.evadid.server.share.WorkbookShares
import it.evadid.workbook.session.share.WorkbookShareCommands
import it.evadid.server.database.{MysqlTestDatabase, SqlFailureException, SqlFailureKind}
import it.evadid.server.database.schema.{ColumnAspect, DatabaseSchemaInspector, DatabaseSchemaSetup, SchemaConflict, SchemaValidation}
import it.evadid.server.{BackendServer, TestPlayServerConfig}
import it.evadid.workbook.sync.destination.BackendDatabase
import it.evadid.workbook.sync.destination.DatabaseHistoryFormat
import it.evadid.workbook.sync.destination.DatabaseHistoryFormat.*
import it.evadid.workbook.sync.SQLCommands.*
import it.evadid.distribution.command.ExecutionCommand
import it.evadid.distribution.formats.ExecutionClientResponse
import it.evadid.workbook.session.user.{User, UserConfig, UserTokenInfo}
import it.evadid.workbook.abstractions.InteractionFormat.TextInteractionFormat
import it.evadid.workbook.abstractions.{FeedbackEntity, InteractionFormat, ScaffolderReference}
import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackRecord, FeedbackSource}
import it.evadid.workbook.abstractions.grading.{Assessment, GradingResult, Verdict}
import it.evadid.workbook.abstractions.scaffolding.Hint
import it.evadid.workbook.interactions.gpt.TextInputLlmGrader
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId}
import it.evadid.workbook.interactions.gpt.chat.{Message, MessengerModel}
import it.evadid.workbook.history.*
import it.evadid.workbook.history.events.*
import it.evadid.workbook.sync.{EventSyncStrategy, SyncContext, SyncSuccess, UpdateImportance, UsageContext}
import it.evadid.workbook.sync.remote.{HistoryQuery, HistoryRequest}
import it.evadid.workbook.sync.model.{HistoryInformation, InteractionHistoryJson}
import it.evadid.core.util.logging.{BasicLogger, Logger}
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Instant, LocalDateTime, ZoneOffset}
import java.util.zip.GZIPOutputStream
import scala.util.Using
import munit.FunSuite
import upickle.default.*
import java.util.UUID
import java.util.concurrent.{CountDownLatch, TimeUnit}

/** What the history storage needs MySQL itself for: the HTTP commands end to end, rollback, the text order of
  * timestamps, exact matching under the schema's collations, row locks and schema inspection. The statements each
  * layout sends and how it reads its rows are checked without a database in `HistoryStatementsSpec`.
  */
class InteractionHistoryMysqlSpec extends FunSuite {
  private val format = TextInteractionFormat
  private type History = InteractionHistory[format.type]
  private val logger = BasicLogger()
  private val context = UsageContext(Application.Edusquirrel, Some(WorkbookId("scenario")), UserId("student"))
  private val key = "answer_history"
  private val sync = context.toSyncContext(key)
  private val time = LocalDateTime.of(2026, 11, 9, 12, 13, 14, 123456789).toInstant(ZoneOffset.UTC)

  private def utc(year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0, second: Int = 0, nano: Int = 0) =
    LocalDateTime.of(year, month, day, hour, minute, second, nano).toInstant(ZoneOffset.UTC)

  private def config = MysqlTestDatabase.config.withoutCredentials

  private def grader(index: Int) = TextInputLlmGrader(LanguageMapContentId("test/task"), None,
    TextInteraction.ContentForLlmInteraction(LanguageMapContentId(s"test/criterion-$index"), Map.empty))

  private val transcript = MessengerModel(List(Message("transcript", MessengerModel.pAgent)))

  private def fixtureId(value: String): EventId = EventId(UUID.nameUUIDFromBytes(value.getBytes(UTF_8)).toString)

  /** An answer at `at` with two gradings one second and a scaffolding two seconds later, with IDs fixed by both. */
  private def history(value: String = "first", at: Instant = time): History = {
    val grades = (0 to 1).map(index => GradingResult.completed(grader(index), value, Assessment(Verdict.Correct, None, Some(transcript)), at.plusSeconds(1)))
    val scaffolding = FeedbackRecord(InteractionFormat.hintSource(format, ScaffolderReference("tutor")), InteractionFormat.referenceOf(format, value),
      FeedbackOutcome.Completed(Hint(LanguageMap.universalMap("scaffolding"), FeedbackEntity.LlmEntity, Some(it.evadid.workbook.abstractions.scaffolding.AdditionalInfoLlmScaffolding(transcript)))), at.plusSeconds(2))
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

  private def answers(timestamps: Seq[Instant]): History = timestamps.foldLeft(InteractionHistory.empty(format))((history, at) =>
    history.addEvent(AnswerChangedEvent[format.type](at.toString, at, UpdateImportance.MAJOR)))

  private def histories = HistoryDatabase(MysqlTestDatabase.config, SchemaValidation())

  private def encoded(history: History): InteractionHistoryJson = InteractionHistoryJson.fromHistory(format, history)

  private def store(history: History, storage: DatabaseHistoryFormat = RelationalFormat, at: SyncContext = sync) = {
    val request = StoreToDbRequest(at, encoded(history), config, storage)
    histories.run(request, logger)(_.store(request))
  }

  /** A listing of `keys` (by default those the tests store under) of `usage`. */
  private def fetchRequest(storage: DatabaseHistoryFormat, keys: Seq[String] = Seq(key, "unknown-text-id"), usage: UsageContext = context,
      query: Set[SyncContext] => HistoryQuery[SyncContext] = HistoryQuery.AllKnown(_)) =
    FetchHistoryInformationRequest(HistoryRequest(Seq(query(keys.map(usage.toSyncContext).toSet)), Map.empty),
      EventSyncStrategy.SYNC_EVERYTHING, config, storage)

  private def answer(request: FetchHistoryInformationRequest, logger: Logger = logger): HistoryInformation =
    histories.run(request, logger)(_.fetch(request))

  /** Every event stored for the listed keys, read as a cache does: listed, then the content of those only reported. */
  private def fetch(request: FetchHistoryInformationRequest, logger: Logger = logger): Map[SyncContext, InteractionHistoryJson] = {
    val listed = answer(request, logger)
    val all = listed.combine(answer(request.copy(request = HistoryRequest(Seq(HistoryQuery.Details(
      listed.metadataOnly.view.mapValues(_.map(_.eventId).toSet).toMap)), Map.empty)), logger))
    (all.historyOnlyLatest.keySet ++ all.full.keySet).map { key =>
      val parts = all.historyOnlyLatest.get(key).toSeq ++ all.full.get(key)
      val format = parts.head.format
      key -> InteractionHistoryJson.fromHistory(format, InteractionHistory(format, InteractionEvents(parts.flatMap(_.typedAs(format).orFail.events.values).toSet)))
    }.toMap
  }

  private def scalar(sql: String): Long = MysqlTestDatabase.withConnection { connection =>
    Using.resource(connection.createStatement())(statement => Using.resource(statement.executeQuery(sql))(rows => {
      rows.next();
      rows.getLong(1)
    }))
  }

  private def execute(sql: String): Unit =
    MysqlTestDatabase.withConnection(connection => Using.resource(connection.createStatement())(_.executeUpdate(sql)))

  private def command[I: Writer](name: String, request: I): ExecutionCommand = ExecutionCommand(name, writeJs(request))

  override def beforeAll(): Unit = MysqlTestDatabase.withConnection(MysqlTestDatabase.reset)

  override def beforeEach(context: BeforeEach): Unit = MysqlTestDatabase.withConnection(MysqlTestDatabase.clearRows)

  override def afterAll(): Unit = MysqlTestDatabase.withConnection(MysqlTestDatabase.reset)

  test("gzip HTTP commands store and fetch in both layouts; other accounts' contexts are refused") {
    val server = BackendServer.createServer(TestPlayServerConfig())(BackendServer.routes(MysqlTestDatabase.serverConfig))
    val client = HttpClient.newHttpClient()
    val user = User("Sync test", context.userId, "sync-test@example.test")
    val account = User.UserInDatabase(user, UserConfig.defaults(isLocalAccount = false))
    MysqlTestDatabase.withConnection(AccountRows(_, logger).insertUser(user, account.config))
    val token = SignedTokens(MysqlTestDatabase.serverConfig.tokenSecret).createToken(account)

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

      def load(usage: UsageContext = context) = send(command(fetchHistoryInformationCommand.name, fetchRequest(storage, usage = usage)))

      // Each history is one answer with its feedback: the latest, sent in full.
      val fetched = load().throwIfContainsError.result.toOption.get.getAs[HistoryInformation].historyOnlyLatest
      assertEquals(fetched(sync).typedAs(format).orFail, history(), storage.toString)
      assertEquals(fetched(textContext).typedAs(TextInteractionFormat).orFail, text, storage.toString)
      assert(load(context.copy(userId = UserId("another-user"))).result.isLeft, "another account's histories are not read")

      val forged = bulk.copy(syncContexts = Seq(sync, sync.copy(userId = UserId("another-user"))),
        histories = Seq(encoded(history("must not be stored")), encoded(history("forged"))))
      assert(send(command(bulkStoreToDbCommand.name, forged)).result.isLeft)
      assertEquals(fetch(fetchRequest(storage))(sync).typedAs(format).orFail, history(), "nothing of a refused request is stored")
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
      val error = intercept[SqlFailureException](histories.run(request, logger)(_.storeAll(request)))
      assertEquals(error.kind, SqlFailureKind.ValueOutOfRange, error.getMessage)
      assertEquals(fetch(fetchRequest(storage)), Map.empty[SyncContext, InteractionHistoryJson], storage.toString)
      store(history(), storage)
      assertEquals(fetch(fetchRequest(storage))(sync).typedAs(format).orFail, history())
    }
    assertEquals(scalar("SELECT COUNT(*) FROM sync_context_id"), 1L)
  }

  test("relational polls return the events stored after their cursor, whatever their time; deletes remove events by ID") {
    store(history())
    val listed = answer(fetchRequest(RelationalFormat))
    assertEquals(listed.historyOnlyLatest(sync).typedAs(format).orFail, history())
    assertEquals(scalar(s"SELECT COUNT(*) FROM answer_event WHERE timestamp_nano = '2026-11-09T12:13:14.123456789Z'"), 1L,
      "times are stored as nine-digit ISO 8601 text")
    val older = answers(Seq(Instant.parse("-999999999-01-01T00:00:00Z"), utc(0, 1, 1), time.minusNanos(1)))
    store(older)
    val polled = answer(fetchRequest(RelationalFormat, query = keys => HistoryQuery.StoredSince(listed.cursors.filter((key, _) => keys(key)))))
    assertEquals(polled.full(sync).eventIds, older.events.ids)
    assertEquals(answer(fetchRequest(RelationalFormat, query = _ => HistoryQuery.StoredSince(polled.cursors))).full(sync).eventIds, Set.empty[EventId])
    val deleted = DeleteHistoryEventsRequest(Map(sync -> older.events.ids), config, RelationalFormat)
    assertEquals(histories.run(deleted, logger)(_.delete(deleted)).elementsRemoved, older.events.ids)
    assertEquals(fetch(fetchRequest(RelationalFormat))(sync).typedAs(format).orFail, history())
  }

  test("variable IDs and contexts match exactly: case, trailing spaces, JSON and LIKE metacharacters") {
    val keys = Seq("plain", "with \"quote\"", "per%cent_under", "back\\slash", "Plain", "plain ")
    val programs = Seq(context, context.copy(scenarioId = Some(WorkbookId("SCENARIO"))), context.copy(scenarioId = Some(WorkbookId("scenario "))))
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
    assertEquals(fetch(fetchRequest(BlobFormat))(sync).typedAs(format).orFail, deltas.reduce(_.mergeWith(_)))
  }

  test("setup leaves an existing database untouched and creates nothing on conflict") {
    store(history())
    MysqlTestDatabase.withConnection { connection =>
      try {
        assert(!DatabaseSchemaSetup.setupIfEmpty(connection, logger).created)
        assertEquals(fetch(fetchRequest(RelationalFormat))(sync).typedAs(format).orFail, history())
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
    val ready = new CountDownLatch(2)
    val attempts = List.fill(2)(Future {
      MysqlTestDatabase.withConnection { connection =>
        ready.countDown()
        assert(ready.await(5, TimeUnit.SECONDS))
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
    assertEquals(cached.run(request, logger)(_.fetch(request)), HistoryInformation.empty)
    try {
      execute("ALTER TABLE sync_context_id MODIFY program_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL")
      execute("ALTER TABLE `user` MODIFY `mailVerified` TINYINT NOT NULL DEFAULT 0")
      execute("ALTER TABLE answer_event ADD UNIQUE KEY wrong_single_answer (sync_id)")
      val report = MysqlTestDatabase.withConnection(DatabaseSchemaInspector.inspect(_))
      assert(report.conflicts.contains(SchemaConflict.ColumnDiffers("sync_context_id", "program_id", ColumnAspect.Collation)), report.toString)
      assert(report.conflicts.exists {
        case SchemaConflict.TypeDiffers("user", "mailVerified", _, _) => true
        case _ => false
      }, report.toString)
      assert(report.conflicts.contains(SchemaConflict.UnexpectedUniqueKey("answer_event", Seq("sync_id"))), report.toString)
      assert(!MysqlTestDatabase.withConnection(DatabaseSchemaSetup.setupIfEmpty(_, logger)).created, "nothing is repaired")
      assertEquals(MysqlTestDatabase.withConnection(DatabaseSchemaInspector.inspect(_)).conflicts, report.conflicts)
      assertEquals(cached.run(request, logger)(_.fetch(request)), HistoryInformation.empty, "validated once per server start")
      intercept[IllegalArgumentException](fetch(request))
      val blob = fetchRequest(BlobFormat)
      execute("DROP TABLE blob_history")
      intercept[IllegalArgumentException](cached.run(blob, logger)(_.fetch(blob)))
      MysqlTestDatabase.withConnection(MysqlTestDatabase.reset)
      assertEquals(cached.run(blob, logger)(_.fetch(blob)), HistoryInformation.empty, "a repaired schema becomes usable")
    } finally MysqlTestDatabase.withConnection(MysqlTestDatabase.reset)
  }

  test("workbook shares reach only confirmed teachers, can be revoked, and give the teacher the learner's latest answers") {
    val shares = WorkbookShares(MysqlTestDatabase.config, histories)
    val student = User("Student", context.userId, "student@example.test")
    val teacher = User("Teacher", UserId("teacher"), "teacher@example.test")
    val classmate = User("Classmate", UserId("classmate"), "classmate@example.test")
    MysqlTestDatabase.withConnection { connection =>
      val rows = AccountRows(connection, logger)
      Seq(student, teacher, classmate).foreach(rows.insertUser(_, UserConfig.defaults(isLocalAccount = false)))
    }
    store(history("latest"))
    val workbook = context.scenarioId.get

    def await[A](result: scala.concurrent.Future[A]): A = scala.concurrent.Await.result(result, scala.concurrent.duration.Duration(10, "s"))
    def share(named: String) = await(shares.share(WorkbookShareCommands.ShareRequest(workbook, named), student, logger))
    def classOf(reader: User) = await(shares.classAnswers(WorkbookShareCommands.ClassRequest(workbook, Set(key)), reader, logger))

    assertEquals(share("nobody@example.test"), WorkbookShareCommands.ShareOutcome.UnknownAccount)
    assertEquals(share(student.id.text), WorkbookShareCommands.ShareOutcome.OwnAccount)
    assertEquals(share(teacher.mail), WorkbookShareCommands.ShareOutcome.NotATeacher)
    execute("UPDATE `user` SET `teacherVerified` = TRUE WHERE `id` IN ('teacher', 'classmate')")
    // By mail (in any case) or by user ID; sharing again keeps the one share.
    val shared = share(" Teacher@Example.Test ")
    assertEquals(share(teacher.id.text), shared)
    assertEquals(await(shares.list(student, logger)).map(_.teacher), Seq(teacher))

    val read = classOf(teacher)
    assertEquals(read.shares.map(_.student), Seq(student))
    assertEquals(read.latest.historyOnlyLatest.keySet, Set(sync))
    assertEquals(classOf(classmate), WorkbookShareCommands.ClassAnswers(Nil, HistoryInformation.empty))

    assert(await(shares.revoke(WorkbookShareCommands.RevokeRequest(workbook, teacher.id), student, logger)))
    assertEquals(classOf(teacher), WorkbookShareCommands.ClassAnswers(Nil, HistoryInformation.empty))
  }
}
