package it.evadid.server.account

import it.evadid.workbook.session.user.UserId
import it.evadid.workbook.session.user.UserCredentials
import it.evadid.server.commands.{CommandAccess, CommandLogWriter}
import it.evadid.server.database.{MysqlTestDatabase, SqlStatements}
import it.evadid.server.events.llm.LlmCompletion
import it.evadid.server.events.mail.MailSender

import it.evadid.workbook.session.user.{AllUserInfo, User, UserConfig}
import it.evadid.workbook.session.user.User.{SingleAccessToken, UserInDatabase}
import it.evadid.workbook.session.user.UserCommands.*
import it.evadid.workbook.sync.destination.DatabaseConfigWithCredentials
import it.evadid.workbook.sync.destination.DatabaseHistoryFormat
import it.evadid.core.util.logging.BasicLogger
import munit.FunSuite

import java.sql.Connection
import java.net.InetAddress
import it.evadid.distribution.command.ExecutionCommand
import it.evadid.workbook.sync.SQLCommands
import it.evadid.workbook.interactions.gpt.LLMCommands
import it.evadid.workbook.session.MailCommands
import it.evadid.workbook.session.SubmissionCommands.{SubmitSessionEvent, submitSessionCommand}
import it.evadid.server.events.submission.SubmissionFixtures
import it.evadid.workbook.session.SessionData
import upickle.default.{read, writeJs}
import java.time.{Duration, Instant}
import scala.concurrent.{Await, ExecutionContext, Future}
import scala.concurrent.duration.*
import scala.util.Using
import it.evadid.workbook.interactions.gpt.LlmConfiguration
import it.evadid.workbook.sync.SyncInformation
import java.time.temporal.ChronoUnit
import it.evadid.workbook.sync.destination.SyncDestinationDefinition

/** Explicitly invoked against a disposable local MySQL database; never sends mail. */
class UserAccountMysqlSpec extends FunSuite {
  private val logger = BasicLogger()
  private val config = UserConfig.defaults(isLocalAccount = false)
  private val alice = User("Änne O'Connor 🐿", UserId("alice"), "Alice@Example.Invalid")
  private val bob = User("Bob", UserId("bob"), "bob@example.invalid")

  private def normalized(user: User): User = user.copy(mail = user.mail.toLowerCase)

  private lazy val tokens = SignedTokens(MysqlTestDatabase.serverConfig.tokenSecret)
  private lazy val accounts = AccountCommands(MysqlTestDatabase.config, tokens, MailSender(None), "operator@example.invalid")
  private lazy val commandLog = CommandLogWriter(Some(MysqlTestDatabase.config))

  private def withDatabase[A](run: Connection => A): A = MysqlTestDatabase.withConnection(run)

  private def queries[A](run: AccountRows => A): A =
    withDatabase(connection => run(AccountRows(connection, logger)))

  private def await[A](result: Future[A]): A = Await.result(result, 10.seconds)

  private def mailVerified(control: AccountRows, id: UserId): Option[Boolean] = control.readUserInfoFromDb(id).map(_.mailVerified)

  private def logged(command: ExecutionCommand, received: Instant, user: Option[User], address: InetAddress): Option[Long] =
    await(commandLog.record(command, CommandAccess.RequestContext(received, address, user), logger))

  private def register(user: User = alice): CreateAccountResponse =
    await(accounts.handleCreateAccountCommand(
      CreateAccountRequest(AllUserInfo(user, UserCredentials(signedBackendToken = None), config)), logger))

  private def login(mail: String, token: SingleAccessToken): LoginResponse =
    await(accounts.handleLoginCommand(LoginRequest(mail, Left(token)), logger))

  override def beforeAll(): Unit = {
    // The handlers use SQL_* too. Refuse to create/clear tables outside this fixture.
    require(sys.env.get("SQL_DATABASE").contains("edusquirrel_account_test"),
      "MySQL integration tests require SQL_DATABASE=edusquirrel_account_test")
    require(sys.env.get("SQL_HOST").exists(Set("127.0.0.1", "localhost")),
      "MySQL integration tests require a disposable database on localhost")
    withDatabase(MysqlTestDatabase.reset)
  }

  override def beforeEach(context: BeforeEach): Unit = withDatabase { connection =>
    Using.resource(connection.createStatement()) { statement =>
      statement.executeUpdate("DELETE FROM `submissionLog`")
      statement.executeUpdate("DELETE FROM `syncedLog`")
      statement.executeUpdate("DELETE FROM `commandLog`")
      statement.executeUpdate("DELETE FROM `feedbackLlmLog`")
      statement.executeUpdate("DELETE FROM `loginTokens`")
      statement.executeUpdate("DELETE FROM `user`")
    }
    AccountRows(connection, logger).insertUser(User.Anonymous, UserConfig(Nil, isOnlineAccount = false))
  }

  test("registration persists Unicode identity, normalized email and current account settings") {
    val response = register()
    assert(response.accountCreated)
    assert(response.token.exists(tokens.isTokenValid(logger, _)))
    queries { control =>
      val expected = UserInDatabase(normalized(alice), config)
      assertEquals(control.readUserInfoFromDb(alice.id), Some(expected))
      assertEquals(control.findUserWithMail("ALICE@EXAMPLE.INVALID"), Some(expected))
      assertEquals(control.readUserInfoFromDb(UserId("missing")), None)
      assertEquals(control.findUserWithMail("missing@example.invalid"), None)
      assertEquals(mailVerified(control, alice.id), Some(false))
      assertEquals(mailVerified(control, UserId("missing")), None)
    }
  }

  test("account writes never persist supplied session credentials") {
    val credentials = UserCredentials(singleAccessToken = Some(SingleAccessToken("ephemeral-login-secret")),
      llmApiConfig = Some(LlmConfiguration("https://fixture.invalid/chat", "model", Some("ephemeral-llm-secret"))),
      databaseConfig = Some(DatabaseConfigWithCredentials("mysql", "fixture.invalid", "3306", "history", "owner", "ephemeral-db-secret")))
    val destination = SyncDestinationDefinition.SyncDestinationBasedOnHistoryDatabase(
      credentials.databaseConfig.get, DatabaseHistoryFormat.RelationalFormat, buffered = false)
    val settings = UserConfig(List(SyncInformation(destination)), isOnlineAccount = true)
    val info = AllUserInfo(alice, credentials, settings)
    assert(await(accounts.handleCreateAccountCommand(CreateAccountRequest(info), logger)).accountCreated)
    assert(await(accounts.handleUpdateAccountCommand(UpdateAccountRequest(info), logger)).accountChanged)
    withDatabase { connection =>
      Using.resource(connection.createStatement()) { statement =>
        Using.resource(statement.executeQuery("SELECT config FROM user WHERE id='alice'")) { rows =>
          assert(rows.next())
          val saved = rows.getString(1)
          assert(!saved.contains("ephemeral-"))
          assert(!saved.contains("credentials"))
        }
      }
    }
  }

  test("a login-code request for an unknown account reports it without sending mail") {
    val response = await(accounts.requestAuthMail(AuthMailRequest("missing@example.invalid"), logger))
    assertEquals(response, MailCommands.SendMailResponse(None, false))
  }

  test("invalid stored login codes are discarded and replaced rather than preventing login") {
    assert(register().accountCreated)
    val renewed = queries { control =>
      control.upsertToken(alice.id, SingleAccessToken("", Instant.now().plus(Duration.ofHours(1))))
      assertEquals(control.getTokenFromDb(alice.id), None)
      val token = control.ensureTokenInDb(alice.id).get
      assert(token.token.matches("[0-9a-f]{40}"))
      assertEquals(control.getTokenFromDb(alice.id).map(_.token), Some(token.token))
      token
    }
    assert(login(alice.mail, renewed).loginSucceeded)
  }

  test("duplicate registration rejects an existing email or ID without replacing the account") {
    assert(register().accountCreated)
    val duplicateMail = register(bob.copy(mail = "ALICE@EXAMPLE.INVALID"))
    val duplicateId = register(bob.copy(id = alice.id))
    assertEquals(duplicateMail, CreateAccountResponse(false, None))
    assertEquals(duplicateId, CreateAccountResponse(false, None))
    queries { control =>
      assertEquals(control.readUserInfoFromDb(alice.id), Some(UserInDatabase(normalized(alice), config)))
      assertEquals(control.readUserInfoFromDb(bob.id), None)
    }
  }

  test("account updates persist changed identity and settings without modifying another account") {
    assert(register().accountCreated)
    assert(register(bob).accountCreated)
    queries(control => List(alice.id, bob.id).foreach(id => assert(control.markMailVerified(id))))
    val changed = alice.copy(name = "Updated ' name", mail = "Changed@Example.Invalid")
    val settings = UserConfig(Nil, isOnlineAccount = true)
    val response = await(accounts.handleUpdateAccountCommand(
      UpdateAccountRequest(AllUserInfo(changed, UserCredentials(signedBackendToken = None), settings)), logger))
    assert(response.accountChanged)
    assertEquals(response.token.map(_.info.user), Some(normalized(changed)))
    assert(!response.token.exists(_.info.mailVerified))
    queries { control =>
      assertEquals(control.findUserWithMail(alice.mail), None)
      assertEquals(control.readUserInfoFromDb(alice.id), Some(UserInDatabase(normalized(changed), settings)))
      assertEquals(control.readUserInfoFromDb(bob.id), Some(UserInDatabase(bob, config, mailVerified = true)))
      assert(control.updateUser(bob.copy(name = "Bob renamed", mail = "BOB@example.invalid"), config))
      assertEquals(mailVerified(control, bob.id), Some(true))
    }
  }

  test("mail and ID lookups treat SQL syntax as literal input") {
    assert(register().accountCreated)
    queries { control =>
      assertEquals(control.findUserWithMail("' OR 1=1 -- "), None)
      assertEquals(control.readUserInfoFromDb(UserId("' OR 1=1 -- ")), None)
      assertEquals(control.getTokenFromDb(UserId("' OR 1=1 -- ")), None)
    }
  }

  test("token provisioning persists and reuses a live token, replaces expired tokens, and rejects unknown users") {
    assert(register().accountCreated)
    queries { control =>
      assertEquals(control.ensureTokenInDb(UserId("missing")), None)
      val before = Instant.now().minusSeconds(1)
      val first = control.ensureTokenInDb(alice.id).get
      assert(first.expires.isAfter(before))
      val stored = control.getTokenFromDb(alice.id).get
      assertEquals(stored.token, first.token)
      // MySQL rounds nanoseconds to the column's microsecond precision.
      assert(math.abs(Duration.between(first.expires, stored.expires).toNanos) <= 1000)
      assertEquals(control.ensureTokenInDb(alice.id), Some(stored))

      val expired = SingleAccessToken("expired-fixture", Instant.now().minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.SECONDS).plusNanos(123456000))
      control.upsertToken(alice.id, expired)
      assertEquals(control.getTokenFromDb(alice.id), Some(expired))
      val renewed = control.ensureTokenInDb(alice.id).get
      assert(renewed.token != expired.token)
      assert(renewed.expires.isAfter(Instant.now()))
      assertEquals(control.getTokenFromDb(alice.id).map(_.token), Some(renewed.token))
    }
  }

  test("login validates the stored code, account and database expiry rather than the submitted expiry") {
    assert(register().accountCreated)
    assert(register(bob).accountCreated)
    val token = SingleAccessToken("alice-fixture", Instant.now().plus(Duration.ofHours(1)).truncatedTo(ChronoUnit.SECONDS).plusNanos(123456000))
    queries(_.upsertToken(alice.id, token))
    assert(!login(alice.mail, token.copy(token = "wrong")).loginSucceeded)
    assert(!login(bob.mail, token).loginSucceeded)
    assertEquals(queries(control => List(alice.id, bob.id).map(mailVerified(control, _))), List(Some(false), Some(false)))
    val unknown = login("missing@example.invalid", token)
    assert(!unknown.userKnown)
    assert(!unknown.loginSucceeded)
    val response = login("ALICE@EXAMPLE.INVALID", token.copy(expires = Instant.now().minus(Duration.ofDays(366))))
    assert(response.loginSucceeded)
    assertEquals(response.allUserInfo.map(_.user), Some(normalized(alice)))
    assertEquals(response.allUserInfo.map(_.config), Some(config))
    assert(response.allUserInfo.flatMap(_.credentials.signedBackendToken).exists(token => tokens.isTokenValid(logger, token) && token.info.mailVerified))
    assertEquals(queries(control => List(alice.id, bob.id).map(mailVerified(control, _))), List(Some(true), Some(false)))

    queries(_.upsertToken(alice.id, token.copy(expires = Instant.now().minus(Duration.ofDays(1)))))
    assert(!login(alice.mail, token).loginSucceeded)
  }

  test("signed-token login is bound to the stored account and safely rejects missing accounts") {
    val token = register().token.get
    assert(register(bob).accountCreated)

    def signedLogin(mail: String): LoginResponse = await(accounts.handleLoginCommand(
      LoginRequest(mail, Right(token)), logger))

    assert(signedLogin(alice.mail).loginSucceeded)
    assertEquals(queries(mailVerified(_, alice.id)), Some(false))
    assert(!signedLogin(bob.mail).loginSucceeded)
    assert(!signedLogin("missing@example.invalid").loginSucceeded)
  }

  test("tokens claim the stored verification; a mail change resets only the mail's, and only verified accounts ask to be teachers") {
    val token = register().token.get
    assert(!token.info.mailVerified && !token.info.teacherVerified)

    def teacherRequest = accounts.requestTeacherVerification(TeacherVerificationRequest("I teach.", Nil), alice, logger)

    assert(Await.ready(teacherRequest, 10.seconds).value.exists(_.isFailure))
    withDatabase { connection =>
      Using.resource(connection.createStatement())(_.executeUpdate(
        "UPDATE `user` SET `mailVerified` = TRUE, `teacherVerified` = TRUE WHERE `id` = 'alice'"))
    }
    // A signed-token login issues a token with the current claims, e.g. after the operator confirmed a teacher.
    val renewed = await(accounts.handleLoginCommand(LoginRequest(alice.mail, Right(token)), logger)).allUserInfo
      .flatMap(_.credentials.signedBackendToken).get
    assert(tokens.isTokenValid(logger, renewed))
    assert(renewed.info.mailVerified && renewed.info.teacherVerified)
    val moved = await(accounts.handleUpdateAccountCommand(UpdateAccountRequest(
      AllUserInfo(alice.copy(mail = "moved@example.invalid"), UserCredentials(), config)), logger))
    assert(moved.accountChanged)
    assert(moved.token.exists(token => !token.info.mailVerified && token.info.teacherVerified))
  }

  test("malformed account settings do not block identity lookup or login and leave other settings intact") {
    assert(register().accountCreated)
    assert(register(bob).accountCreated)
    val otherSettings = UserConfig(Nil, isOnlineAccount = true)
    assert(queries(_.updateUser(bob, otherSettings)))
    withDatabase { connection =>
      Using.resource(connection.prepareStatement("UPDATE `user` SET `config` = ? WHERE `id` = ?")) { statement =>
        statement.setString(1, "{invalid settings")
        statement.setString(2, alice.id.text)
        assertEquals(statement.executeUpdate(), 1)
      }
    }
    val token = queries { control =>
      assertEquals(control.readUserInfoFromDb(alice.id), Some(UserInDatabase(normalized(alice), UserConfig.defaults(isLocalAccount = false))))
      assertEquals(control.readUserInfoFromDb(bob.id).map(_.config), Some(otherSettings))
      control.ensureTokenInDb(alice.id).get
    }
    assert(login(alice.mail, token).loginSucceeded)
  }

  private def logRows(table: String): List[List[String]] = withDatabase { connection =>
    Using.resource(connection.createStatement()) { statement =>
      Using.resource(statement.executeQuery(s"SELECT `type`, `userid`, `ipAddress`, `payload` FROM `$table` ORDER BY `id`")) { rows =>
        Iterator.continually(rows.next()).takeWhile(identity).map { _ =>
          (1 to 4).map(rows.getString).toList
        }.toList
      }
    }
  }

  test("ordinary and sync commands log in separate tables with account IDs and IPv4/IPv6 addresses") {
    val token = register().token.get
    val address = InetAddress.getByName("2001:db8::42")
    val ordinary = ExecutionCommand("login-command", ujson.Obj("event" -> "fixture"))
    logged(ordinary, Instant.now(), Some(token.info.user), address)
    val sync = ExecutionCommand(SQLCommands.bulkStoreToDbCommand.name, ujson.Obj("event" -> "sync fixture"))
    logged(sync, Instant.now(), None, InetAddress.getByName("192.0.2.12"))
    assertEquals(logRows("commandLog").map(_.take(3)), List(List(ordinary.name, alice.id, address.getHostAddress)))
    assertEquals(logRows("syncedLog").map(_.take(3)), List(List(sync.name, User.Anonymous.id, "192.0.2.12")))
  }

  test("feedback requests are logged in feedbackLlmLog with the requesting account, without the API key, and get token counts later") {
    val token = register().token.get
    val request = LLMCommands.MessageHistoryCompletionRequest.of("learner answer", "instructions",
      Some(LlmConfiguration("https://llm.example", "model", Some("private-api-key"))), user = Some(alice))
    val command = ExecutionCommand(LLMCommands.messageHistoryCompletionCommand.name, writeJs(request))
    val row = logged(command, Instant.now(), Some(token.info.user), InetAddress.getLoopbackAddress)
    assert(row.nonEmpty)
    val List(List(name, userId, _, payload)) = logRows("feedbackLlmLog")
    assertEquals((name, userId), (command.name, alice.id.text))
    assertEquals(read[LLMCommands.MessageHistoryCompletionRequest](ujson.read(payload)("json")),
      request.copy(llmConfiguration = request.llmConfiguration.map(_.copy(apiKey = None))))
    assert(!payload.contains("private-api-key"))
    assertEquals(feedbackRows, List((Some(alice.id.text), None, None)))
    assertEquals(logRows("commandLog"), Nil)
    assertEquals(logRows("syncedLog"), Nil)
    await(commandLog.recordTokens(row.get, LlmCompletion.TokenUsage(Some(120), Some(34)), logger))
    assertEquals(feedbackRows, List((Some(alice.id.text), Some(120L), Some(34L))))
    await(commandLog.recordTokens(row.get, LlmCompletion.TokenUsage(Some(120), None), logger))
    assertEquals(feedbackRows, List((Some(alice.id.text), Some(120L), None)))
  }

  /** `userIdInRequest`, `inputTokenForRequest` and `outputTokenForRequest` of every `feedbackLlmLog` row. */
  private def feedbackRows: List[(Option[String], Option[Long], Option[Long])] = withDatabase { connection =>
    Using.resource(connection.createStatement()) { statement =>
      Using.resource(statement.executeQuery(
        "SELECT `userIdInRequest`, `inputTokenForRequest`, `outputTokenForRequest` FROM `feedbackLlmLog` ORDER BY `id`")) { rows =>
        def count(column: Int): Option[Long] = Option(rows.getObject(column)).map(_ => rows.getLong(column))

        Iterator.continually(rows.next()).takeWhile(identity).map(_ => (Option(rows.getString(1)), count(2), count(3))).toList
      }
    }
  }

  test("a feedback request of a local account is logged under Anonymous with the account in its payload and userIdInRequest") {
    val local = User.createNewUser("Local Learner", "local@example.invalid")
    val request = LLMCommands.MessageHistoryCompletionRequest.of("learner answer", "instructions", user = Some(local))
    logged(ExecutionCommand(LLMCommands.messageHistoryCompletionCommand.name, writeJs(request)), Instant.now(), None, InetAddress.getLoopbackAddress)
    val List(List(_, userId, _, payload)) = logRows("feedbackLlmLog")
    assertEquals(userId, User.Anonymous.id.text)
    assertEquals(read[LLMCommands.MessageHistoryCompletionRequest](ujson.read(payload)("json")).user, Some(local))
    assertEquals(feedbackRows, List((Some(local.id.text), None, None)))
    logged(ExecutionCommand(LLMCommands.messageHistoryCompletionCommand.name, writeJs(request.copy(user = None))),
      Instant.now(), None, InetAddress.getLoopbackAddress)
    assertEquals(feedbackRows.map(_._1), List(Some(local.id.text), None))
  }

  test("an anonymous submission is logged once in submissionLog, without credentials and outside commandLog") {
    val session = SubmissionFixtures.session()
    val command = ExecutionCommand(submitSessionCommand.name, writeJs(SubmitSessionEvent(session)))
    val received = Instant.parse("2026-11-27T10:16:00.123456Z")
    logged(command, received, None, InetAddress.getByName("2001:db8::7"))
    val rows = withDatabase { connection =>
      Using.resource(connection.createStatement()) { statement =>
        Using.resource(statement.executeQuery(
          "SELECT `timestamp`, `ipAddress`, `userid`, `sessionDataSerialized` FROM `submissionLog`")) { result =>
          Iterator.continually(result.next()).takeWhile(identity).map(_ =>
            (SqlStatements.instant(result.getString(1)), result.getString(2), result.getString(3), result.getString(4))).toList
        }
      }
    }
    val List((timestamp, address, userId, serialized)) = rows
    assertEquals(timestamp, received)
    assertEquals(address, "2001:db8:0:0:0:0:0:7")
    assertEquals(userId, User.Anonymous.id.text)
    assertEquals(read[SessionData](serialized), session.withoutCredentials)
    assert(!serialized.contains("private-"))
    assertEquals(logRows("commandLog"), Nil)
  }

  test("an account update cannot take over another account's mail address") {
    assert(register().accountCreated)
    assert(register(bob).accountCreated)
    val response = await(accounts.handleUpdateAccountCommand(UpdateAccountRequest(
      AllUserInfo(bob.copy(mail = "ALICE@example.invalid"), UserCredentials(signedBackendToken = None), config)), logger))
    assert(!response.accountChanged)
    queries { control =>
      assertEquals(control.findUserWithMail(alice.mail).map(_.user.id), Some(alice.id))
      assertEquals(control.readUserInfoFromDb(bob.id).map(_.user), Some(bob))
    }
    val ghost = await(accounts.handleUpdateAccountCommand(UpdateAccountRequest(
      AllUserInfo(User("Ghost", UserId("missing"), "ghost@example.invalid"), UserCredentials(signedBackendToken = None), config)), logger))
    assert(!ghost.accountChanged && ghost.token.isEmpty, "an update of an account that is not stored issues no token")
  }

  test("concurrent registrations of one mail address create exactly one account") {
    given ExecutionContext = ExecutionContext.global

    val attempts = (1 to 8).map(index => User(s"Racer $index", UserId(s"racer-$index"), "race@example.invalid"))
    val results = await(Future.traverse(attempts)(user => Future(register(user))))
    assertEquals(results.count(_.accountCreated), 1)
    assertEquals(queries(_.findUserWithMail("race@example.invalid")).size, 1)
  }

  test("checking a login code never creates or replaces one") {
    assert(register().accountCreated)
    assert(!login(alice.mail, SingleAccessToken("guess", Instant.now().plus(Duration.ofHours(1)))).loginSucceeded)
    assertEquals(queries(_.getTokenFromDb(alice.id)), None)
    val expired = SingleAccessToken("expired-fixture", Instant.now().minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.SECONDS).plusNanos(123456000))
    queries(_.upsertToken(alice.id, expired))
    assert(!login(alice.mail, expired).loginSucceeded)
    assertEquals(queries(_.getTokenFromDb(alice.id)), Some(expired))
  }
}
