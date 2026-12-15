package it.evadid.homepage.control.change

import it.evadid.core.datastructures.language.{AppLanguage, LanguageSelection}

import it.evadid.core.datastructures.language.LanguageConfig


import com.raquo.airstream.state.Var
import it.evadid.core.datastructures.language.{AppLanguage, LanguageMapContentId}
import it.evadid.core.datastructures.language.control.LanguageMapStorage
import it.evadid.core.datastructures.user.*
import it.evadid.core.datastructures.user.User.SingleAccessToken
import it.evadid.core.datastructures.user.UserTokenInfo.SignedToken
import it.evadid.distribution.commandTypes.UserCommands
import it.evadid.distribution.commandTypes.UserCommands.*
import it.evadid.homepage.control.{FakeBackend, RecordingLoggers}
import it.evadid.homepage.control.RecordingLoggers.recovered
import it.evadid.homepage.workbook.syncDestination.{InMemoryIndexedDb, LocalIndexedDbStorageSyncHandler}
import com.raquo.airstream.core.AirstreamError
import scala.scalajs.js
import it.evadid.homepage.control.model.{AllDisplayInfo, FullInfo, HomepageInfo}
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import org.scalajs.dom
import upickle.default.write
import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}

/** Sign-in, registration and session changes against an in-memory backend. */
class UserSessionControlSpec extends EditorDomSuite {
  private given ExecutionContext = ExecutionContext.global
  override protected def jsdomGlobals: List[String] = super.jsdomGlobals :+ "localStorage"
  private val backend = FakeBackend()
  override def beforeEach(context: BeforeEach): Unit = { dom.window.localStorage.clear(); backend.install() }
  override def afterEach(context: AfterEach): Unit = backend.uninstall()

  private def page(loggers: RecordingLoggers = RecordingLoggers()) =
    FullInfo(HomepageInfo(LanguageSelection(AppLanguage.German, AppLanguage.Python), None, None, AllDisplayInfo(false, None), LanguageMapStorage.empty), loggers.info)
  private val localConfig = UserConfig(Nil, isOnlineAccount = false)
  private val student = AllUserInfo.createNewUser("Ada Student", "ada@school.example", UserConfig(Nil, isOnlineAccount = true))
  private def signed(user: User) = SignedToken(UserTokenInfo(user, Instant.now(), Instant.now().plus(java.time.Duration.ofDays(1))), "signature")
  private def failure[T](future: Future[T]): Future[String] = future.failed.map {
    case AuthenticationFailure(key) => key
    case other => s"unexpected: $other"
  }

  test("registration validates mail and name, reports refused accounts and signs in with the issued token") {
    val control = page().userSessionControl
    val issued = Var(Vector.empty[CreateAccountRequest])
    val responses = Var(List(CreateAccountResponse(false, None), CreateAccountResponse(true, None)))
    backend.answer(UserCommands.createAccountCommand) { request =>
      issued.update(_ :+ request)
      val next = responses.now().headOption.getOrElse(CreateAccountResponse(true, Some(signed(request.userInfo.user))))
      responses.update(_.drop(1))
      Future.successful(next)
    }
    for {
      invalidMail <- failure(control.tryOnlineRegistration("Ada", "not-a-mail"))
      noName <- failure(control.tryOnlineRegistration("  ", "ada@school.example"))
      exists <- failure(control.tryOnlineRegistration("Ada", "ada@school.example"))
      noToken <- failure(control.tryOnlineRegistration("Ada", "ada@school.example"))
      _ <- control.tryOnlineRegistration(" Ada Student ", "  ADA@School.example ")
    } yield {
      assertEquals(List(invalidMail, noName, exists, noToken), List("login/errorEmail", "login/errorName", "login/errorAccountExists", "login/errorRegistration"))
      assertEquals(issued.now().size, 3, "invalid input is rejected before contacting the backend")
      assertEquals(issued.now().last.userInfo.user.mail, "ada@school.example", "mail addresses are normalized")
      val user = control.fullInfo.current.userInfo.getOrElse(fail("not signed in"))
      assertEquals(user.user.name, "Ada Student")
      assert(user.config.isOnlineAccount)
      assertEquals(user.credentials.signedBackendToken.map(_.info.user), Some(issued.now().last.userInfo.user))
      val saved = dom.window.localStorage.getItem("edusquirrel-alluserinfo")
      assert(saved.contains("ada@school.example") && !saved.contains("signature"), "only public preferences are saved")
    }
  }

  test("a changed structure editor configuration stays with the user: saved in the browser and in an online account") {
    val control = page().userSessionControl
    val updates = Var(Vector.empty[UpdateAccountRequest])
    backend.answer(UserCommands.updateAccountCommand) { request =>
      updates.update(_ :+ request)
      Future.successful(UpdateAccountResponse(true, signed(request.allUserInfo.user)))
    }
    val online = student.copy(credentials = UserCredentials(signedBackendToken = Some(signed(student.user))))
    val changed = FractionalCodeEditorConfig(FractionalEditorMode.Uml, UmlDisplayConfig(shouldShowPrivateMembers = true),
      showFlowchartGutter = false)
    for {
      _ <- control.changeUser(Some(online))
      _ = control.fullInfo.homepage.structureEditorConfig.set(changed)
      _ <- eventually(updates.now().nonEmpty, "saved in the account after a pause", attempts = 600)
    } yield {
      assertEquals(control.fullInfo.current.userInfo.map(_.config.structureEditorConfig), Some(changed))
      assertEquals(control.loadSavedProfile().map(_.config.structureEditorConfig), Some(changed), "saved in the browser")
      assertEquals(updates.now().map(_.allUserInfo), Vector(online.copy(credentials = UserCredentials(),
        config = online.config.copy(structureEditorConfig = changed))), "one update, without credentials")
    }
  }

  test("signing in with an access token reports unknown users, invalid tokens and missing accounts") {
    val control = page().userSessionControl
    val token = SingleAccessToken("123456")
    val logins = Var(Vector.empty[LoginRequest])
    val responses = Var(List(LoginResponse(false, false, None), LoginResponse(true, false, None), LoginResponse(true, true, None)))
    backend.answer(UserCommands.loginCommand) { request =>
      logins.update(_ :+ request)
      val next = responses.now().headOption.getOrElse(LoginResponse(true, true,
        Some(student.copy(credentials = UserCredentials(signedBackendToken = Some(signed(student.user)))))))
      responses.update(_.drop(1))
      Future.successful(next)
    }
    dom.window.localStorage.setItem("edusquirrel-alluserinfo", write(SavedUserPreferences(student.user, student.config)))
    for {
      unknown <- failure(control.tryLoginWith(" Ada@School.example", token))
      _ = assertEquals(dom.window.localStorage.getItem("edusquirrel-alluserinfo"), null, "a failed login forgets the saved login")
      invalid <- failure(control.tryLoginWith("ada@school.example", token))
      missing <- failure(control.tryLoginWith("ada@school.example", token))
      _ <- control.tryLoginWith("ada@school.example", token)
    } yield {
      assertEquals(List(unknown, invalid, missing), List("login/errorUnknownUser", "login/errorInvalidToken", "login/errorLogin"))
      assertEquals(logins.now().head, LoginRequest("ada@school.example", Left(token)))
      val credentials = control.fullInfo.current.userInfo.get.credentials
      assertEquals(credentials.singleAccessToken, Some(token), "the access token is kept for this session")
      assertEquals(credentials.signedBackendToken.map(_.tokenStringWithSignature), Some("signature"))
      assertEquals(backend.requests(UserCommands.loginCommand.name).head, "", "token logins send no signed token")
    }
  }

  test("an unreachable backend fails the login with a readable error") {
    val control = page().userSessionControl
    control.tryLoginWith("ada@school.example", SingleAccessToken("1")).failed.map { error =>
      assert(error.getMessage.contains("503"), error.getMessage)
      assertEquals(control.fullInfo.current.userInfo, None)
    }
  }

  test("automatic login restores a named local profile; an online account it cannot sign in keeps only its pre-fill") {
    val local = AllUserInfo.createNewUser("Local Learner", "local@school.example", localConfig)
    val control = page().userSessionControl
    for {
      nothing <- control.tryAutoLogin().failed.map(_.getMessage)
      _ = dom.window.localStorage.setItem("edusquirrel-alluserinfo", write(SavedUserPreferences(student.user, student.config)))
      online <- failure(control.tryAutoLogin())
      _ = assertEquals(control.fullInfo.current.userInfo, None, "the login page shows")
      _ = assertEquals(control.loginIdentity.now(), Some(student.user), "pre-filled with the cached account")
      _ = assertEquals(dom.window.localStorage.getItem("edusquirrel-alluserinfo"), null, "the cached login is cleared")
      _ = dom.window.localStorage.setItem("edusquirrel-alluserinfo", write(SavedUserPreferences(local.user, local.config)))
      _ <- control.tryAutoLogin()
    } yield {
      assertEquals(nothing, "No cached login available")
      assertEquals(online, "login/errorLogin", "saved preferences never contain the signed token")
      assertEquals(control.fullInfo.current.userInfo.map(_.user), Some(local.user))
      assertEquals(control.fullInfo.current.userInfo.map(_.credentials), Some(UserCredentials()))
    }
  }

  test("an online account the backend cannot confirm is never continued locally or anonymously") {
    val control = page().userSessionControl
    for {
      _ <- control.tryLoginOrLocalRegistration(Some(student.user), Some(student.config)).failed
    } yield {
      assertEquals(control.fullInfo.current.userInfo, None, "the login page shows")
      assertEquals(control.loginIdentity.now(), Some(student.user), "pre-filled with the account")
    }
  }

  test("a local start without a name is anonymous and survives a reload until an explicit logout") {
    val control = page().userSessionControl
    val local = AllUserInfo.createNewUser("Local Learner", "local@school.example", localConfig)
    for {
      _ <- control.tryLocalRegistration(Some(local.user), Some(localConfig))
      _ <- control.tryLoginOrLocalRegistration(None, None)
      anonymous = control.fullInfo.current.userInfo.getOrElse(fail("not signed in"))
      _ = {
        assert(!anonymous.config.isOnlineAccount, "the config flag marks the account as local")
        assertEquals(anonymous.config, UserConfig.defaults(isLocalAccount = true), "local users sync only to the browser")
        assertEquals((anonymous.user.name, anonymous.user.mail), ("Anonymous", "anonymous@evadid.it"))
        assertEquals(control.loginIdentity.now(), Some(anonymous.user), "the login page shows the local user's defaults")
      }
      reloaded = page().userSessionControl
      _ <- reloaded.tryAutoLogin()
      _ = {
        assertEquals(reloaded.fullInfo.current.userInfo.map(_.user), Some(anonymous.user), "a reload keeps the local user")
        assertEquals(reloaded.loginIdentity.now(), Some(anonymous.user), "the restored local user pre-fills the login page")
      }
      _ <- reloaded.changeUser(None)
      afterLogout = page().userSessionControl
      reason <- afterLogout.tryAutoLogin().failed.map(_.getMessage)
    } yield {
      assertEquals(reason, "No cached login available")
      assertEquals(afterLogout.fullInfo.current.userInfo, None, "logging out ends the local session")
      assertEquals(dom.window.localStorage.getItem("edusquirrel-alluserinfo"), null)
    }
  }

  test("changing users replaces the bindings; repeating a change or signing out keeps state consistent") {
    val element = it.evadid.workbook.interactions.basic.TextInteraction("answer")
    val section = it.evadid.workbook.elements.structure.WorkbookSection("section",
      it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata(LanguageMapContentId("spec/section")), Seq(element))
    val workbook = it.evadid.workbook.elements.structure.Workbook("workbook", it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata(
      Set.empty, Set.empty, LanguageMapContentId("spec/title"), LanguageConfig(Seq(AppLanguage.English))), Seq(section))
    val info = FullInfo(HomepageInfo(LanguageSelection(AppLanguage.German, AppLanguage.Python), Some(it.evadid.workbook.session.AllWorkbookInfo(workbook,
      it.evadid.workbook.session.WorkbookConfig(Some(section)), Map.empty)), None, AllDisplayInfo(false, None), LanguageMapStorage.empty))
    val control = info.userSessionControl
    val first = AllUserInfo.createNewUser("First", "first@school.example", localConfig)
    val second = AllUserInfo.createNewUser("Second", "second@school.example", localConfig)
    def session = info.interactions.info.session
    val initial = session
    for {
      _ <- control.changeUser(Some(first))
      afterFirst = session
      _ <- control.changeUser(Some(first))
      _ = assertEquals(session, afterFirst, "the same user keeps the answers")
      _ <- control.changeUser(Some(second))
      _ = assertNotEquals(session, afterFirst, "another user gets default answers of their own")
      _ = assert(dom.window.localStorage.getItem("edusquirrel-alluserinfo").contains("second@school.example"))
      _ <- control.changeUser(None)
    } yield {
      assertNotEquals(afterFirst, initial)
      assertEquals(info.current.userInfo, None)
      assertEquals(dom.window.localStorage.getItem("edusquirrel-alluserinfo"), null, "signing out removes the saved login")
      intercept[IllegalArgumentException](control.updateCredentials(UserCredentials()))
    }
  }

  test("credentials, display, language and workbook settings change only the page's state") {
    val info = page()
    val control = info.userSessionControl
    val user = AllUserInfo.createNewUser("Cred", "cred@school.example", localConfig)
    info.displayControl.updateDisplay(_.copy(collapsedNavigation = true))
    assert(info.homepageInfoNow().displayInfo.collapsedNavigation)
    info.displayControl.changeHumanLanguage(AppLanguage.English)
    assertEquals(info.homepageInfoNow().languageSelection.human, AppLanguage.English)
    info.workbookNavigationControl.updateWorkbookConfig(identity)
    assertEquals(info.homepageInfoNow().workbookInfo, None, "no workbook, nothing to configure")
    val llm = it.evadid.llm.LlmConfiguration("http://localhost:1234/v1/chat/completions", "local-model", None, Some(100))
    for {
      _ <- control.changeUser(Some(user))
      _ <- control.updateCredentials(UserCredentials(llmApiConfig = Some(llm)))
    } yield {
      assertEquals(info.current.userInfo.flatMap(_.credentials.llmApiConfig), Some(llm))
      assertEquals(info.workbookContextInformation.llmConfiguration, Some(llm), "feedback requests use the new configuration")
      assert(!dom.window.localStorage.getItem("edusquirrel-alluserinfo").contains("local-model"), "credentials stay out of browser storage")
    }
  }

  /* MALFORMED DATA: each read of stored or received data that cannot be used is ignored with a warning, and the rest
   * of the page goes on as if it had not been there. */

  private val cacheDb = LocalIndexedDbStorageSyncHandler.instanceForCaching
  private def cached(key: String, value: js.Any): js.Any = js.Dynamic.literal(id = key, value = value)
  private def cachedValue(db: InMemoryIndexedDb, key: String): js.Any =
    db.records(cacheDb.dbName, cacheDb.storeName).get(key).fold(js.undefined)(_.asInstanceOf[js.Dynamic].value)

  test("a malformed cached login is discarded with a warning; the saved profile signs in and the other cached data stays") {
    val local = AllUserInfo.createNewUser("Local Learner", "local@school.example", localConfig)
    val valid = ujson.read(write(local)).obj
    def without(field: String) = ujson.write(ujson.Obj.from(valid.filterNot(_._1 == field)))
    def withNull(field: String) = ujson.write(ujson.Obj.from(valid.map((key, value) => key -> (if key == field then ujson.Null else value))))
    val malformed: Seq[(String, js.Any)] = Seq("{not json", "[]", "null", without("user"), withNull("user"), withNull("config"))
      .map(text => text -> cached("edusquirrel-session", text)) ++ Seq(
      "a record without a value" -> js.Dynamic.literal(id = "edusquirrel-session"),
      "a number" -> cached("edusquirrel-session", 42))
    malformed.foldLeft(Future.unit) { case (before, (clue, record)) => before.flatMap(_ => InMemoryIndexedDb.installedDuring { db =>
      dom.window.localStorage.clear()
      db.put(cacheDb.dbName, cacheDb.storeName, "edusquirrel-session", record)
      db.put(cacheDb.dbName, cacheDb.storeName, "tripleCache", cached("tripleCache", "unrelated"))
      dom.window.localStorage.setItem("edusquirrel-alluserinfo", write(SavedUserPreferences(local.user, local.config)))
      val loggers = RecordingLoggers()
      val control = page(loggers).userSessionControl
      control.tryAutoLogin().map { _ =>
        assertEquals(control.fullInfo.current.userInfo.map(_.user), Some(local.user), clue)
        assert(recovered(loggers.content, "Discarded an invalid cached login") || recovered(loggers.content, "Could not read cached login"),
          s"$clue: ${loggers.content.getOut()}")
        assertEquals(cachedValue(db, "tripleCache"), "unrelated": js.Any, clue)
        assert(cachedValue(db, "edusquirrel-session").asInstanceOf[String].contains("local@school.example"), s"$clue: the login is cached anew")
        assert(dom.window.localStorage.getItem("edusquirrel-alluserinfo").contains("local@school.example"), s"$clue: the saved profile is kept")
      }
    }) }
  }

  test("a saved profile whose parts are null is discarded with a warning before it reaches the page") {
    val local = AllUserInfo.createNewUser("Local Learner", "local@school.example", localConfig)
    val saved = ujson.read(write(SavedUserPreferences(local.user, local.config))).obj
    Seq("user", "config").foldLeft(Future.unit) { (before, field) => before.flatMap { _ =>
      dom.window.localStorage.setItem("edusquirrel-alluserinfo", ujson.write(ujson.Obj.from(saved.map((key, value) => key -> (if key == field then ujson.Null else value)))))
      dom.window.localStorage.setItem("unrelated", "kept")
      val loggers = RecordingLoggers()
      val control = page(loggers).userSessionControl
      control.tryAutoLogin().failed.map { error =>
        assertEquals(error.getMessage, "No cached login available", field)
        assertEquals(control.fullInfo.current.userInfo, None, field)
        assertEquals(control.loginIdentity.now(), None, field)
        assert(recovered(loggers.content, "Discarded an invalid saved login"), s"$field: ${loggers.content.getOut()}")
        assertEquals(dom.window.localStorage.getItem("unrelated"), "kept")
      }
    } }
  }

  test("malformed answer records in IndexedDB are ignored with a warning; installing the user restores the readable ones") {
    import it.evadid.workbook.abstractions.InteractionFormat.{ProgrammingExerciseWithLlmScaffoldingAndGrading, TextInteractionFormat}
    import it.evadid.workbook.history.InteractionHistory
    import it.evadid.workbook.history.events.{AnswerChangedEvent, InteractionEvent, InteractionEvents}
    import it.evadid.workbook.interactions.basic.TextInteraction
    import it.evadid.workbook.interactions.programming.state.ProgrammingState
    import it.evadid.workbook.sync.{SyncContext, UpdateImportance, UsageContext}
    import it.evadid.workbook.sync.destination.SyncDestinationDefinition.defaultBrowserHistory
    import it.evadid.workbook.sync.model.InteractionHistoryJson
    val names = Seq("restored", "noValue", "number", "brokenJson", "otherFormat", "otherSchema")
    val interactions = names.map(TextInteraction(_))
    val section = it.evadid.workbook.elements.structure.WorkbookSection("section",
      it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata(LanguageMapContentId("spec/section")), interactions)
    val workbook = it.evadid.workbook.elements.structure.Workbook("workbook", it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata(
      Set.empty, Set.empty, LanguageMapContentId("spec/title"), LanguageConfig(Seq(AppLanguage.English))), Seq(section))
    val local = AllUserInfo.createNewUser("Local Learner", "local@school.example", UserConfig.defaults(isLocalAccount = true))
    val at = Instant.parse("2026-03-01T09:00:00Z")
    val saved = InteractionHistory(TextInteractionFormat, InteractionEvents(Set(
      AnswerChangedEvent[TextInteractionFormat.type]("saved answer", at, UpdateImportance.MAJOR): InteractionEvent[TextInteractionFormat.type])))
    val programming = ProgrammingExerciseWithLlmScaffoldingAndGrading
    val program = InteractionHistory(programming, InteractionEvents(Set(AnswerChangedEvent[programming.type](
      ProgrammingState.fromRaw("forward(1)", AppLanguage.Python), at, UpdateImportance.MAJOR): InteractionEvent[programming.type])))
    val unhandled = Var(Vector.empty[Throwable])
    val collect: Throwable => Unit = error => unhandled.update(_ :+ error)
    AirstreamError.registerUnhandledErrorCallback(collect)
    InMemoryIndexedDb.installedDuring { db =>
      val loggers = RecordingLoggers()
      val info = FullInfo(HomepageInfo(LanguageSelection(AppLanguage.English, AppLanguage.Python), Some(it.evadid.workbook.session.AllWorkbookInfo(workbook,
        it.evadid.workbook.session.WorkbookConfig(Some(section)), Map.empty)), None, AllDisplayInfo(false, None), LanguageMapStorage.empty), loggers.info)
      val context = UsageContext("edusquirrel", workbook.workbookId, local.user.personId)
      def put(name: String, record: String => js.Any): Unit = {
        val key = SyncContext.serializer.serialize(context.toSyncContext(interactions.find(_.elementId == name).get.keyForSerialization))
        db.put(defaultBrowserHistory.dbName, defaultBrowserHistory.storeName, key, record(key))
      }
      put("restored", key => js.Dynamic.literal(id = key, value = InteractionHistoryJson.fromHistory(TextInteractionFormat, saved).serialized))
      put("noValue", key => js.Dynamic.literal(id = key))
      put("number", key => js.Dynamic.literal(id = key, value = 7))
      put("brokenJson", key => js.Dynamic.literal(id = key, value = "{\"format\": "))
      put("otherFormat", key => js.Dynamic.literal(id = key, value = InteractionHistoryJson.fromHistory(programming, program).serialized))
      put("otherSchema", key => js.Dynamic.literal(id = key, value = """{"format": "TextInteractionFormat", "historyJson": {"events": 3}}"""))
      // Views read every interaction's grading, as the workbook's jump rail does.
      val owner = new com.raquo.airstream.ownership.ManualOwner
      info.reporters.all.now().values.foreach(_.grading.report.foreach(_ => ())(using owner))
      for {
        _ <- info.userSessionControl.changeUser(Some(local))
        _ <- info.interactions.sync.ensureSynced()
      } yield {
        owner.killSubscriptions()
        assertEquals(unhandled.now(), Vector.empty, "no error escapes into the page's signals")
        assertEquals(info.current.userInfo.map(_.user), Some(local.user))
        assertEquals(info.interactions.currentValue(interactions.head), "saved answer")
        interactions.tail.foreach(interaction => assertEquals(info.interactions.currentValue(interaction), interaction.defaultValue, interaction.elementId))
        assert(recovered(loggers.sync, "Ignored an unreadable IndexedDB record"), loggers.sync.getOut())
        assert(loggers.sync.getOut().contains("Recovered from exception by: Discarded"), loggers.sync.getOut())
        assertEquals(loggers.sync.getErr() + loggers.content.getErr(), "", "nothing is reported as an error")
      }
    }.transform { result => AirstreamError.unregisterUnhandledErrorCallback(collect); result }
  }

  test("a malformed or unexpected backend answer fails the login with a warning and changes nothing") {
    val local = AllUserInfo.createNewUser("Local Learner", "local@school.example", localConfig)
    Seq("{not json" -> 200, "" -> 200, """{"unexpected": true}""" -> 200, "<html>Bad gateway</html>" -> 502, "[]" -> 401).foldLeft(Future.unit) { case (before, (body, status)) =>
      before.flatMap { _ =>
        backend.answerRaw(UserCommands.loginCommand, body, status)
        val loggers = RecordingLoggers()
        val control = page(loggers).userSessionControl
        for {
          _ <- control.tryLocalRegistration(Some(local.user), Some(localConfig))
          _ = dom.window.localStorage.setItem("unrelated", "kept")
          error <- control.tryLoginWith("ada@school.example", SingleAccessToken("1")).failed
        } yield {
          assert(recovered(loggers.content, "login attempt failed"), s"$body: ${loggers.content.getOut()}")
          assertEquals(control.fullInfo.current.userInfo.map(_.user), Some(local.user), s"$body: the signed-in user stays")
          assert(dom.window.localStorage.getItem("edusquirrel-alluserinfo").contains("local@school.example"), body)
          assertEquals(dom.window.localStorage.getItem("unrelated"), "kept")
        }
      }
    }
  }

  test("a stored history of another format under a choice exercise's key is ignored with a warning; the choice keeps its default") {
    import it.evadid.core.datastructures.language.{LanguageMap, WorkbookContent}
    import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
    import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.choice.WorkbookContentChoiceInteractionRenderer
    import it.evadid.workbook.abstractions.FeedbackRunningBehavior
    import it.evadid.workbook.abstractions.InteractionFormat.TextInteractionFormat
    import it.evadid.workbook.history.InteractionHistory
    import it.evadid.workbook.history.events.{AnswerChangedEvent, InteractionEvent, InteractionEvents}
    import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
    import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction.*
    import it.evadid.workbook.sync.{SyncContext, UpdateImportance, UsageContext}
    import it.evadid.workbook.sync.destination.SyncDestinationDefinition.defaultBrowserHistory
    import it.evadid.workbook.sync.model.InteractionHistoryJson
    val options = Seq("First", "Second").map(text =>
      ChoiceOptionWorkbookContent(WorkbookContent(LanguageMap.universal[HumanLanguage](it.evadid.core.datastructures.language.LanguageMapContent.plain(text))), None))
    // An automatic ID that another workbook's text exercise had too.
    val choice = WorkbookContentChoiceInteraction("auto-id-5", ChoiceConfig(LanguageMapContentId("spec/prompt"), Some(false), FeedbackRunningBehavior.RUN_ONLY_MANUALLY), options)
    val section = it.evadid.workbook.elements.structure.WorkbookSection("section",
      it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata(LanguageMapContentId("spec/section")), Seq(choice))
    val workbook = it.evadid.workbook.elements.structure.Workbook("workbook", it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata(
      Set.empty, Set.empty, LanguageMapContentId("spec/title"), LanguageConfig(Seq(AppLanguage.English))), Seq(section))
    val local = AllUserInfo.createNewUser("Local Learner", "local@school.example", UserConfig.defaults(isLocalAccount = true))
    val text = InteractionHistory(TextInteractionFormat, InteractionEvents(Set(
      AnswerChangedEvent[TextInteractionFormat.type]("", Instant.parse("2026-03-01T09:00:00Z"), UpdateImportance.MAJOR): InteractionEvent[TextInteractionFormat.type])))
    val unhandled = Var(Vector.empty[Throwable])
    val collect: Throwable => Unit = error => unhandled.update(_ :+ error)
    AirstreamError.registerUnhandledErrorCallback(collect)
    InMemoryIndexedDb.installedDuring { db =>
      val loggers = RecordingLoggers()
      val info = FullInfo(HomepageInfo(LanguageSelection(AppLanguage.English, AppLanguage.Python), Some(it.evadid.workbook.session.AllWorkbookInfo(workbook,
        it.evadid.workbook.session.WorkbookConfig(Some(section)), Map.empty)), None, AllDisplayInfo(false, None), LanguageMapStorage.empty), loggers.info)
      assertEquals(choice.keyForSerialization, "auto-id-5_history")
      val key = SyncContext.serializer.serialize(UsageContext("edusquirrel", workbook.workbookId, local.user.personId).toSyncContext(choice.keyForSerialization))
      db.put(defaultBrowserHistory.dbName, defaultBrowserHistory.storeName, key,
        js.Dynamic.literal(id = key, value = InteractionHistoryJson.fromHistory(TextInteractionFormat, text).serialized))
      val close = mount(WorkbookContentChoiceInteractionRenderer.renderAppElement(info, choice).getDomElement())
      val owner = new com.raquo.airstream.ownership.ManualOwner
      info.reporters.all.now().values.foreach(_.grading.report.foreach(_ => ())(using owner))
      for {
        _ <- info.userSessionControl.changeUser(Some(local))
        // The sign-in reads the answers once; the test waits for that read instead of starting another.
        _ <- eventually(recovered(loggers.sync, "Discarded the unreadable history of auto-id-5_history"), loggers.sync.getOut())
        _ <- { val settled = scala.concurrent.Promise[Unit](); js.timers.setTimeout(200)(settled.success(())); settled.future }
      } yield {
        owner.killSubscriptions()
        close()
        assertEquals(unhandled.now(), Vector.empty, "no error escapes into the page's signals")
        assertEquals(info.interactions.currentValue(choice), ChoiceState(Seq.empty))
        assertEquals(info.interactions.info.historyOf(choice).latestAnswer.map(_.value), Some(ChoiceState(Seq.empty)))
        val warnings = loggers.sync.getOut().split("Recovered from exception by: ", -1).drop(1)
        assertEquals(warnings.length, 2, loggers.sync.getOut())
        assert(warnings.forall(_.contains("auto-id-5_history")), loggers.sync.getOut())
        assert(warnings.exists(_.contains("History format TextInteractionFormat does not match ChoiceInteractionFormat")), loggers.sync.getOut())
        assert(warnings.exists(_.startsWith("Ignored the history of auto-id-5_history to store")), "the stored record keeps its format")
        assertEquals(loggers.sync.getErr() + loggers.content.getErr(), "", "nothing is reported as an error")
      }
    }.transform { result => AirstreamError.unregisterUnhandledErrorCallback(collect); result }
  }
}
