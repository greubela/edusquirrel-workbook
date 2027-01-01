package it.evadid.workbook.session.user


import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.workbook.session.user.UserId
import it.evadid.workbook.elements.structure.WorkbookLevel
import munit.FunSuite
import java.time.{Duration, Instant, LocalDateTime, ZoneOffset}
import upickle.default.*
import it.evadid.workbook.sync.destination.DatabaseHistoryFormat
import it.evadid.workbook.sync.destination.SyncDestinationDefinition
import it.evadid.workbook.sync.SyncInformation

class UserPackageSpec extends FunSuite {
  test("user names normalize repeated spaces and tabs before email derivation") {
    assertEquals(User.cleanUserName("  ADA   Lovelace\t "), "Ada Lovelace")
    assertEquals(User.deriveHuMail("  ADA   Lovelace  "), Some("ada.lovelace@student.hu-berlin.de"))
    assertEquals(User.deriveHuMail("Ada"), None)
    assertEquals(User.cleanUserName(""), "")
  }
  test("mail-derived names split dots, hyphens and underscores without treating digits as separators") {
    assertEquals(User.deriveNameFromMail("ada.lovelace@example.org"), Some("Ada Lovelace"))
    assertEquals(User.deriveNameFromMail("ada2_lovelace@example.org"), Some("Ada2 Lovelace"))
    assertEquals(User.deriveNameFromMail("ada-lovelace@example.org"), Some("Ada Lovelace"))
    assertEquals(User.deriveNameFromMail("ada@example.org"), None)
    assertEquals(User.deriveNameFromMail("invalid"), None)
  }
  test("initials and new users have stable identity fields") {
    val first = User.createNewUser("ADA", "LOVELACE", "ada@example.org")
    val second = User.createNewUser("ADA LOVELACE", "ada@example.org")
    assertEquals(first.name, "Ada Lovelace")
    assertEquals(first.initials, "AL")
    assertEquals(first.personId, first.id.text)
    assertEquals(first.abbreviation, Some("AL"))
    assert(first.id != second.id)
    assertEquals(User("", UserId("empty"), "").initials, "?")
    assertEquals(User("Ada", UserId("single"), "").initials, "A")
  }
  test("email validation handles blank, null, valid and malformed values") {
    List("ada@example.org", "ada+work@example.org", " ada@example.org ").foreach(mail => assert(User.isEmail(mail)))
    List(null, "", " ", "ada", "ada@", "@example.org", "ada@-example.org", "ada example.org").foreach(mail => assert(!User.isEmail(mail)))
  }
  test("user and database records have default codecs") {
    val user = User("Ada", UserId("id"), "ada@example.org")
    assertEquals(read[User](write(user)), user)
    val record = User.UserInDatabase(user, UserConfig(Nil, isOnlineAccount = true))
    assertEquals(read[User.UserInDatabase](write(record)), record)
  }
  test("secure access tokens are distinct, hexadecimal, expire after 30 minutes and round-trip") {
    val before = Instant.now()
    val first = User.SingleAccessToken.generateSecureToken()
    val second = User.SingleAccessToken.generateSecureToken()
    val after = Instant.now()
    assert(first.token.matches("[0-9a-f]{40}"))
    assert(first.token != second.token)
    assert(!first.expires.isBefore(before.plus(Duration.ofMinutes(30))))
    assert(!first.expires.isAfter(after.plus(Duration.ofMinutes(30))))
    assertEquals(read[User.SingleAccessToken](write(first)), first)
    assertEquals(User.SingleAccessToken("existing").token, "existing")
  }
  test("token information and signed tokens preserve users and timestamps") {
    val user = User("Ada", UserId("id"), "ada@example.org")
    val created = LocalDateTime.of(2025, 1, 1, 12, 0).toInstant(ZoneOffset.UTC)
    val info = UserTokenInfo(user, created, created.plus(Duration.ofHours(1)))
    assertEquals(read[UserTokenInfo](info.toJson), info)
    val signed = UserTokenInfo.SignedToken(info, "signed-value")
    assertEquals(read[UserTokenInfo.SignedToken](signed.toJson), signed)
    assertEquals(UserTokenInfo.SignedToken.cookieKey, "Authorization")
  }
  test("the account status follows the profile kind, the token's life and its verification claims") {
    val user = User("Ada", UserId("id"), "ada@example.org")
    val now = LocalDateTime.of(2026, 1, 1, 12, 0).toInstant(ZoneOffset.UTC)

    def token(expires: Instant, mail: Boolean, teacher: Boolean) =
      Some(UserTokenInfo.SignedToken(UserTokenInfo(user, now.minusSeconds(60), expires, mail, teacher), "signed"))

    def info(online: Boolean, signed: Option[UserTokenInfo.SignedToken]) =
      AllUserInfo(user, UserCredentials(signedBackendToken = signed), UserConfig.defaults(isLocalAccount = !online))

    val live = now.plusSeconds(60)
    assertEquals(AccountStatus.of(info(online = false, token(live, mail = true, teacher = true)), now), AccountStatus.Offline)
    assertEquals(AccountStatus.of(info(online = true, None), now), AccountStatus.LoggedOut)
    assertEquals(AccountStatus.of(info(online = true, token(now, mail = true, teacher = true)), now), AccountStatus.LoggedOut)
    assertEquals(AccountStatus.of(info(online = true, token(live, mail = false, teacher = true)), now), AccountStatus.Registered)
    assertEquals(AccountStatus.of(info(online = true, token(live, mail = true, teacher = false)), now), AccountStatus.Verified)
    assert(AccountStatus.isVerifiedTeacher(info(online = true, token(live, mail = false, teacher = true)), now))
    assert(!AccountStatus.isVerifiedTeacher(info(online = true, token(now, mail = true, teacher = true)), now))
    // The teacher mode needs both the confirmation and the setting.
    val teacher = info(online = true, token(live, mail = true, teacher = true))
    assert(AccountStatus.usesTeacherMode(teacher, now))
    assert(!AccountStatus.usesTeacherMode(teacher.copy(config = teacher.config.copy(teacherMode = false)), now))
    assert(!AccountStatus.usesTeacherMode(info(online = true, token(live, mail = true, teacher = false)), now))
    // Tokens issued before the claims existed read as unverified.
    val legacy = """{"user":{"name":"Ada","id":"id","mail":"ada@example.org"},"createdAt":"2026-01-01T12:00:00Z","expiresAt":"2027-01-01T12:00:00Z"}"""
    assert(!read[UserTokenInfo](legacy).mailVerified && !read[UserTokenInfo](legacy).teacherVerified)
  }

  test("an offline profile goes online keeping its settings, adding the server destinations only when asked") {
    val local = UserConfig.defaults(isLocalAccount = true).copy(preferredLevel = Some(WorkbookLevel.Advanced))
    val kept = local.online(syncToServer = false)
    assertEquals(kept, local.copy(isOnlineAccount = true))
    val synced = local.online(syncToServer = true)
    assertEquals(synced.copy(syncDestinations = Nil), kept.copy(syncDestinations = Nil))
    assertEquals(synced.syncDestinations, UserConfig.defaults(isLocalAccount = false).syncDestinations)
  }

  test("all-user information creates a new user while retaining its account configuration") {
    val config = UserConfig(Nil, isOnlineAccount = false)
    val info = AllUserInfo.createNewUser("ADA LOVELACE", "ada@example.org", config)
    assertEquals(info.user.name, "Ada Lovelace")
    assertEquals(info.credentials.signedBackendToken, None)
    assertEquals(info.config, config)
    assert(info.toString.contains("logged in: false"))
  }

  test("a saved configuration reads missing values as the local account's defaults") {
    val local = UserConfig.defaults(isLocalAccount = true)
    val user = User("Ada", UserId("id"), "ada@example.org")
    assertEquals(read[UserConfig]("{}"), local)
    assertEquals(read[AllUserInfo](ujson.Obj("user" -> writeJs(user), "credentials" -> ujson.Obj(), "config" -> ujson.Obj())),
      AllUserInfo(user, UserCredentials(), local))
    // Values that are present are kept, also within a part whose other values are missing.
    assertEquals(read[UserConfig]("""{"isOnlineAccount": true, "structureEditorConfig": {"mode": "uml"}}"""),
      local.copy(isOnlineAccount = true, structureEditorConfig = FractionalCodeEditorConfig(mode = FractionalEditorMode.Uml)))
    val changed = UserConfig.defaults(isLocalAccount = false).copy(structureEditorConfig =
      FractionalCodeEditorConfig(FractionalEditorMode.Class, UmlDisplayConfig(true, true, Set(KnownDependencies.turtle, KnownDependencies.workbookHelper)), showFlowchartGutter = false))
      .learning(LearnedAction.Checked).copy(teacherMode = false, studyMode = true)
    assertEquals(read[UserConfig](changed.toJson), changed)
    // Keys of settings that no longer exist are ignored.
    assertEquals(read[UserConfig]("""{"formerSetting": true}"""), local)
  }

  test("each standard destination is switched on and off on its own, compared without credentials") {
    import it.evadid.workbook.sync.destination.SyncDestinationDefinition.*
    val online = UserConfig.defaults(isLocalAccount = false)
    val withLatest = online.withSyncTo(defaultBrowserLatest, enabled = true).withSyncTo(defaultBlobDatabase, enabled = false)
    assertEquals(SyncDestinationDefinition.standard.filter(withLatest.syncsTo), Seq(defaultBrowserHistory, defaultBrowserLatest, defaultDatabase))
    assertEquals(withLatest.withSyncTo(defaultBrowserLatest, enabled = true).syncDestinations.size, 3, "switching on twice adds it once")
    assert(online.withoutCredentials.syncsTo(defaultDatabase))
    assert(SyncDestinationDefinition.standard.forall(destination => !online.withSyncTo(destination, enabled = false).syncsTo(destination)))
  }

  test("online defaults include both backend history layouts") {
    import it.evadid.workbook.sync.destination.SyncDestinationDefinition.*
    val remote = UserConfig.defaults(isLocalAccount = false).syncDestinations.map(_.syncDestination).collect {
      case database: SyncDestinationBasedOnHistoryDatabase => database
    }
    assertEquals(remote, Seq(defaultDatabase, defaultBlobDatabase))
    assertEquals(remote.map(_.format).distinct.size, 2)
  }

  test("saved preferences exclude all session secrets and public database information has no credentials") {
    import it.evadid.workbook.sync.destination.DatabaseConfigWithCredentials
    import it.evadid.workbook.interactions.gpt.LlmConfiguration
    val user = User("Ada", UserId("id"), "ada@example.org")
    val credentials = UserCredentials(
      singleAccessToken = Some(User.SingleAccessToken("login-secret")),
      llmApiConfig = Some(LlmConfiguration("https://example.com/chat", "model", Some("llm-secret"))),
      databaseConfig = Some(DatabaseConfigWithCredentials("mysql", "localhost", "3306", "history", "owner", "db-secret")))
    val destination = SyncDestinationDefinition.SyncDestinationBasedOnHistoryDatabase(
      credentials.databaseConfig.get, DatabaseHistoryFormat.RelationalFormat, buffered = false)
    val config = UserConfig(List(SyncInformation(destination)), isOnlineAccount = false)
    val info = AllUserInfo(user, credentials, config)
    assertEquals(read[AllUserInfo](write(info)), info)
    val saved = write(SavedUserPreferences(info.user, info.config.withoutCredentials))
    List("login-secret", "llm-secret", "db-secret", "credentials").foreach(secret => assert(!saved.contains(secret)))
    assertEquals(info.withoutCredentials().credentials, UserCredentials())
    assert(!write(info.withoutCredentials()).contains("db-secret"))
    assert(!write(credentials.databaseConfig.get.withoutCredentials).contains("db-secret"))
    assert(!credentials.toString.contains("secret"))
  }

}
