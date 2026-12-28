package it.evadid.workbook.registry

import it.evadid.workbook.abstractions.ElementId

import it.evadid.workbook.registry.Commands
import it.evadid.workbook.registry.Commands.given
import it.evadid.workbook.sync.SQLCommands
import it.evadid.workbook.session.{MailCommands, SubmissionCommands}
import it.evadid.workbook.session.user.UserCommands
import it.evadid.workbook.interactions.gpt.LLMCommands
import it.evadid.workbook.interactions.sql.SqlEditorCommands
import it.evadid.workbook.interactions.qr.QrCommands
import it.evadid.vm.worker.WorkerCommands

import it.evadid.core.datastructures.language.LanguageConfig

import java.time.Instant


import it.evadid.workbook.sync.destination.BackendDatabase
import it.evadid.distribution.clients.LocalExecutionClient
import it.evadid.distribution.command.{ExecutionCommand, ExecutionCommandFactory, ExecutionProgress}
import it.evadid.core.util.error.SerializedException
import it.evadid.core.datastructures.file.{CopyrightInfo, FileDescription, LoadedFile, NamedDataFileDescription}
import it.evadid.core.util.logging.{BasicLogger, Logger}
import munit.FunSuite
import upickle.default.*

import scala.concurrent.{ExecutionContext, Future}
import java.io.{ByteArrayOutputStream, PrintStream}
import it.evadid.workbook.sync.remote.{HistoryQuery, HistoryRequest}
import it.evadid.workbook.sync.destination.SyncDestinationDefinition
import it.evadid.workbook.sync.EventSyncStrategy
import it.evadid.workbook.interactions.gpt.LlmConfiguration
import it.evadid.distribution.formats.ExecutionClientResponse

class CommandPayloadCodecsSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private def assertLogsOmitPrivate(logger: Logger): Unit = {
    assert(!logger.getOut().contains("private"))
    assert(!logger.getErr().contains("private"))
  }

  private def fileAt(url: String, copyright: CopyrightInfo, bytes: Array[Byte]): FileDescription = new FileDescription {
    def copyrightInfo = copyright

    def asUrlString = url

    def loadData(): Future[LoadedFile] = Future.successful(LoadedFile(this, bytes))

    def getChildrenFile(name: String, childCopyright: CopyrightInfo): Option[FileDescription] = None
  }

  test("command log destinations come from registered definitions, with a default, sync, feedback and submission override") {
    import it.evadid.distribution.command.CommandLog
    val syncNames = Set(SQLCommands.StoreToDbCommand.name, SQLCommands.bulkStoreToDbCommand.name, SQLCommands.fetchHistoryInformationCommand.name, SQLCommands.deleteHistoryEventsCommand.name, SQLCommands.clearValuesDbCommand.name, SQLCommands.resetUserHistoriesDbCommand.name)
    val definitions = Commands.registry.commands
    assertEquals(definitions.map(_.name).distinct.size, definitions.size)
    definitions.foreach { definition =>
      val expected = Some(
        if syncNames.contains(definition.name) then CommandLog.SyncAudit
        else if definition.name == SubmissionCommands.submitSessionCommand.name then CommandLog.SessionSubmission
        else if definition.name == LLMCommands.messageHistoryCompletionCommand.name then CommandLog.FeedbackLlmAudit
        else CommandLog.CommandAudit)
      assertEquals(definition.storeLogIntoTable, expected)
      assertEquals(ExecutionCommand(definition.name, ujson.Obj()).storeLogIntoTable, expected)
    }
    assertEquals(ExecutionCommand("unknown-command", ujson.Obj()).storeLogIntoTable, Some(CommandLog.CommandAudit))
    val forged = read[ExecutionCommand](ujson.Obj("name" -> SQLCommands.StoreToDbCommand.name, "json" -> ujson.Obj(),
      "storeLogIntoTable" -> "another_table"))
    assertEquals(forged.storeLogIntoTable, Some(CommandLog.SyncAudit))
  }

  test("bulk histories round-trip with matching keys, redact credentials and reject ambiguous entries") {
    import SQLCommands.*
    import it.evadid.workbook.sync.destination.*
    import it.evadid.workbook.sync.UsageContext
    import it.evadid.workbook.sync.model.InteractionHistoryJson
    import it.evadid.workbook.abstractions.InteractionFormat.TextInteractionFormat
    import it.evadid.workbook.history.InteractionHistory
    val key = UsageContext("program", "workbook", "user").toSyncContext("one")
    val history = InteractionHistoryJson.fromHistory(TextInteractionFormat, InteractionHistory.empty(TextInteractionFormat))
    val credentials = DatabaseConfigWithCredentials("mysql", "localhost", "3306", "test", "private-user", "private-password")
    val request = BulkStoreToDbRequest(Vector(key), Vector(history), credentials, DatabaseHistoryFormat.BlobFormat)
    assertEquals(read[BulkStoreToDbRequest](write(request)), request)
    assertEquals(request.entries.map(_.syncContext), Seq(key))
    val command = ExecutionCommand(bulkStoreToDbCommand.name, writeJs(request))
    assert(!command.stripPrivacySensitiveInformation().toJson.contains("private-"))
    intercept[IllegalArgumentException](request.copy(histories = Seq.empty))
    intercept[IllegalArgumentException](request.copy(syncContexts = Seq(key, key), histories = Seq(history, history)))
  }

  test("online accounts sync to IndexedDB and both backend formats; local accounts only to IndexedDB") {
    import it.evadid.workbook.session.user.UserConfig
    import it.evadid.workbook.sync.EventSyncStrategy.*
    import it.evadid.workbook.sync.SyncInformation
    import it.evadid.workbook.sync.destination.SyncDestinationDefinition.*
    val defaults = UserConfig.defaultSyncDestinations(isLocalAccount = false)
    assertEquals(defaults.size, 3)
    assertEquals(defaults.map(info => info.syncDestination -> info.strategy).toSet,
      Set[(SyncDestinationDefinition, EventSyncStrategy)](defaultBrowserHistory -> SYNC_EVERYTHING, defaultDatabase -> SYNC_SETTLED, defaultBlobDatabase -> SYNC_SETTLED))
    assertEquals(SyncInformation(LocalIndexedDbSyncDefinition(LocalRetention.KEEP_LAST)).strategy, SYNC_LAST)
    // Configurations saved before the strategy followed from the destination stay readable; the old fields are ignored.
    assertEquals(upickle.default.read[SyncInformation](
      """{"syncDestination": {"$type": "LocalIndexedDbSyncDefinition",
      "dbName": "EvaDidInteractionDB", "storeName": "variableHistoryStore", "dbVersion": 1}, "syncStrategy": "SYNC_LAST"}"""),
      SyncInformation(defaultBrowserHistory))
    assertEquals(UserConfig.defaultSyncDestinations(isLocalAccount = true), Seq(SyncInformation(defaultBrowserHistory)))
    assertEquals(UserConfig.defaults(isLocalAccount = true).isOnlineAccount, false)
    val online = UserConfig.defaults(isLocalAccount = false)
    assertEquals(online.isOnlineAccount, true)
    assertEquals(read[UserConfig](write(online)), online)
  }

  test("full resets use an explicit current command and reject ambiguous scopes") {
    import it.evadid.workbook.sync.destination.DatabaseHistoryFormat
    import it.evadid.workbook.sync.UsageContext
    val request = SQLCommands.DeleteInDbRequest(UsageContext("program", "workbook", "user"), None,
      BackendDatabase, DatabaseHistoryFormat.RelationalFormat, allWorkbooks = true)
    assertEquals(read[SQLCommands.DeleteInDbRequest](write(request)), request)
    assertEquals(Commands.registry.forName("reset-user-histories-in-db-request"), Some(SQLCommands.resetUserHistoriesDbCommand))
    intercept[IllegalArgumentException](request.copy(limitToKey = Some("one-variable")))
  }

  test("default sync requests use the current explicit database wire fields on JVM and JavaScript") {
    import it.evadid.workbook.sync.destination.DatabaseHistoryFormat
    import it.evadid.workbook.sync.UsageContext
    val request = SQLCommands.FetchHistoryInformationRequest(HistoryRequest(
      Seq(HistoryQuery.AllKnown(Set(UsageContext("edusquirrel", "workbookTest", "student").toSyncContext("answer")))), Map.empty),
      EventSyncStrategy.SYNC_EVERYTHING, BackendDatabase, DatabaseHistoryFormat.RelationalFormat)
    val encoded = writeJs(request)
    assertEquals(encoded("databaseConfig"), ujson.Str("BackendDatabase"))
    assert(!write(request).contains("herrgreubel"))
  }

  test("both explicit database configurations work in destinations and requests while logs exclude credentials") {
    import it.evadid.workbook.sync.destination.DatabaseConfigWithCredentials
    import it.evadid.workbook.sync.destination.DatabaseConfiguration
    import it.evadid.workbook.sync.destination.DatabaseHistoryFormat
    import it.evadid.workbook.sync.UsageContext
    import it.evadid.workbook.sync.destination.SyncDestinationDefinition.*
    val context = UsageContext("program", "scenario", "user")
    val supplied = DatabaseConfigWithCredentials("mysql", "localhost", "3306", "history", "private-owner", "private-password")
    List[DatabaseConfiguration](supplied.withoutCredentials, supplied).foreach { config =>
      val destination = SyncDestinationBasedOnHistoryDatabase(config, DatabaseHistoryFormat.RelationalFormat, buffered = false)
      assertEquals(read[SyncDestinationBasedOnHistoryDatabase](write(destination)), destination)
      val request = SQLCommands.FetchHistoryInformationRequest(HistoryRequest(
        Seq(HistoryQuery.AllKnown(Set(context.toSyncContext("answer")))), Map.empty),
        EventSyncStrategy.SYNC_EVERYTHING, config, DatabaseHistoryFormat.RelationalFormat)
      assertEquals(read[SQLCommands.FetchHistoryInformationRequest](write(request)), request)
      val command = ExecutionCommand(SQLCommands.fetchHistoryInformationCommand.name, writeJs(request))
      val safe = command.stripPrivacySensitiveInformation()
      assert(!safe.toJson.contains("private-"))
      assertEquals(read[DatabaseConfiguration](safe.json("databaseConfig")), config.withoutCredentials)
      assertEquals(safe.stripPrivacySensitiveInformation(), safe)
    }
  }

  test("account logs cannot retain submitted login codes, session tokens or connection settings") {
    List(UserCommands.loginCommand.name, UserCommands.createAccountCommand.name, UserCommands.updateAccountCommand.name).foreach { name =>
      val payload = ujson.Obj("userMail" -> "fixture@example.invalid", "accessToken" -> "private-code",
        "userInfo" -> ujson.Obj("token" -> "private-token", "config" -> "private-password"),
        "allUserInfo" -> ujson.Obj("token" -> "private-token", "config" -> "private-password"))
      val command = ExecutionCommand(name, payload)
      val safe = command.stripPrivacySensitiveInformation()
      assert(!safe.toJson.contains("private"))
      assertEquals(safe.json("userMail").str, "fixture@example.invalid")
      assertEquals(safe.stripPrivacySensitiveInformation(), safe)
      assert(command.toJson.contains("private-code"))
    }
  }

  test("feedback logging copies retain only bounded metadata without changing execution payloads") {
    val name = LLMCommands.messageHistoryCompletionCommand.name
    val valid = ujson.Obj("history" -> ujson.Obj("messages" -> ujson.Arr(ujson.Obj("text" -> "private source Grüße 🐢"))), "systemPrompt" -> "private instructions",
      "private unknown key" -> ujson.Obj("nested" -> "private extra value"))
    val malformed = List(ujson.Str("private raw body"), ujson.Arr("private array"), ujson.Null,
      ujson.Obj("redacted" -> true, "historyLength" -> "private count", "systemPromptLength" -> -1),
      ujson.Obj("history" -> ujson.Obj("private key" -> "private value"), "systemPrompt" -> false))
    (valid :: malformed).foreach { payload =>
      val command = ExecutionCommand(name, payload)
      val original = write(command)
      val safe = command.stripPrivacySensitiveInformation()
      assertEquals(safe.name, name)
      assertEquals(safe.json.obj.keySet.toSet, Set("redacted", "historyLength", "systemPromptLength"))
      assertEquals(safe.json("redacted"), ujson.Bool(true))
      assert(!safe.toJson.contains("private"))
      assert(!(safe.json eq command.json))
      assertEquals(safe.stripPrivacySensitiveInformation(), safe)
      assertEquals(write(command), original)
      assertEquals(command.toJson, original)
      assertEquals(ujson.write(command.json), ujson.write(payload))
      assertEquals(read[ExecutionCommand](write(command)), command)
    }
    val safe = ExecutionCommand(name, valid).stripPrivacySensitiveInformation()
    assertEquals(safe.json("historyLength").num.toInt, "private source Grüße 🐢".length)
    assertEquals(safe.json("systemPromptLength").num.toInt, valid("systemPrompt").str.length)
    val ordinary = ExecutionCommand("diagnostic-command", ujson.Obj("count" -> 12, "option" -> "full details"))
    assert(ordinary.stripPrivacySensitiveInformation() eq ordinary)
    assertEquals(ordinary.stripPrivacySensitiveInformation().toJson, ordinary.toJson)
  }

  test("LLM commands carry either one complete configuration or no configuration") {
    import it.evadid.workbook.interactions.gpt.LlmConfiguration
    import it.evadid.workbook.interactions.gpt.chat.{Message, MessengerModel}
    for (configuration <- List(None, Some(LlmConfiguration("https://fixture.invalid/chat", "model", Some("api-key"))))) {
      val feedback = LLMCommands.MessageHistoryCompletionRequest.of("prompt", "system", configuration)
      assertEquals(read[LLMCommands.MessageHistoryCompletionRequest](write(feedback)), feedback)
      val logged = ExecutionCommand(LLMCommands.messageHistoryCompletionCommand.name, writeJs(feedback)).stripPrivacySensitiveInformation()
      assert(!logged.toJson.contains("api-key"))
    }
    assertEquals(read[LLMCommands.MessageHistoryCompletionRequest](ujson.Obj("history" -> writeJs(MessengerModel(List(Message("question", MessengerModel.pFallbackStudent)))),
      "systemPrompt" -> "instructions")).llmConfiguration, None)
  }

  test("feedback factory logs omit prompts and client credentials while execution keeps the exact request") {
    val request = LLMCommands.MessageHistoryCompletionRequest.of("private learner source\r\n学校", "private system rules",
      Some(LlmConfiguration("https://fixture.invalid/chat", "model", Some("private-api-key"))))
    val logger = BasicLogger()
    val client = new LocalExecutionClient[LLMCommands.MessageHistoryCompletionRequest, String] {
      override def toString: String = "private client token"

      override def canExecuteCommand(command: ExecutionCommand): Boolean = command.name == LLMCommands.messageHistoryCompletionCommand.name

      override protected def rawExecution(log: Logger, input: LLMCommands.MessageHistoryCompletionRequest, progress: ExecutionProgress): Future[String] = {
        assertEquals(input, request)
        Future.successful("accepted")
      }
    }
    LLMCommands.messageHistoryCompletionCommand.sendCommandTo(client, request, Some(logger)).map { response =>
      assertEquals(response.result, "accepted")
      assertEquals(response.command.json, writeJs(request))
      assert(logger.getOut().contains("historyLength"))
      assertLogsOmitPrivate(logger)
    }
  }

  test("Python command logs omit source, tests, context and packages without changing requests") {
    val factory = WorkerCommands.runPython
    val request = WorkerCommands.RunPythonRequest("private source", Map("private tests" -> ujson.Str("private assertions")),
      List("private package"))
    val logger = BasicLogger()
    val response = WorkerCommands.RunPythonResult(ujson.Null, Nil)
    val client = factory.toLocalExecutionClient((input, _) => {
      assertEquals(input, request)
      Future.successful(response)
    })
    val original = ExecutionCommand(factory.name, writeJs(request))
    val safe = original.stripPrivacySensitiveInformation()
    assertEquals(safe.json.obj.keySet, Set("redacted", "codeLength"))
    assertEquals(safe.json("codeLength"), ujson.Num(request.code.length))
    assertEquals(safe.stripPrivacySensitiveInformation(), safe)
    assertEquals(original.json, writeJs(request))
    List(ujson.Null, ujson.Str("private body"), ujson.Obj("redacted" -> true, "codeLength" -> -1)).foreach { value =>
      val malformed = ExecutionCommand(factory.name, value).stripPrivacySensitiveInformation()
      assertEquals(malformed.json("codeLength"), ujson.Null)
      assert(!malformed.toJson.contains("private"))
    }
    factory.sendCommandTo(client, request, Some(logger)).map { reply =>
      assertEquals(reply.result, response)
      assertEquals(reply.command.json, writeJs(request))
      assert(logger.getOut().contains("codeLength"))
      assertLogsOmitPrivate(logger)
    }
  }


  test("feedback parse and permission errors do not echo their input") {
    val factory = LLMCommands.messageHistoryCompletionCommand
    val client = factory.toLocalExecutionClient((_, _) => Future.successful("unused"))
    val malformed = ExecutionCommand(factory.name, ujson.Obj("history" -> "private source"))
    val logger = BasicLogger()
    Future.unit.flatMap(_ => client.executeResponse(logger, malformed)).failed.flatMap { failure =>
      failure match {
        case error: SerializedException =>
          assert(error.msg.contains("historyLength"))
          assert(!error.toJson.contains("private"))
          assert(error.cause.nonEmpty)
        case other => fail(s"Unexpected parse failure: ${other.getClass.getName}")
      }
      val denied = factory.toLocalExecutionClient((_, _) => Future.successful("unused"), (_, _) => false)
      factory.sendCommandTo(denied, LLMCommands.MessageHistoryCompletionRequest.of("private source", "private instructions"), Some(logger))
        .failed.map { deniedFailure =>
          deniedFailure match {
            case error: SerializedException =>
              assert(error.msg.contains("historyLength"))
              assert(!error.toJson.contains("private"))
              assertEquals(error.cause, None)
            case other => fail(s"Unexpected permission failure: ${other.getClass.getName}")
          }
          assertLogsOmitPrivate(logger)
        }
    }
  }

  test("feedback default-client logging does not print the raw command or credential-bearing client label") {
    val command = ExecutionCommand(LLMCommands.messageHistoryCompletionCommand.name,
      writeJs(LLMCommands.MessageHistoryCompletionRequest.of("private source", "private rules")))
    val client = new LocalExecutionClient[LLMCommands.MessageHistoryCompletionRequest, String] {
      override def toString: String = "private client token"

      override def canExecuteCommand(command: ExecutionCommand): Boolean = true

      override protected def rawExecution(logger: Logger, input: LLMCommands.MessageHistoryCompletionRequest, progress: ExecutionProgress): Future[String] = {
        logger.logWarn("diagnostic marker")
        Future.successful(input.history.orderedMessages.last.text)
      }
    }
    val output = new ByteArrayOutputStream()
    val result = Console.withOut(new PrintStream(output))(client.handleCommand[String](command))
    result.map { response =>
      assertEquals(response.successOrThrow().result, "private source")
      assert(output.toString.contains("diagnostic marker"))
      assert(output.toString.contains("historyLength"))
      assert(!output.toString.contains("private"))
    }
  }

  test("ordinary factory logs retain diagnostic parameter values") {
    val factory = ExecutionCommandFactory[String, String]("diagnostic-command")
    val logger = BasicLogger()
    val client = factory.toLocalExecutionClient((input, _) => Future.successful(input))
    factory.sendCommandTo(client, "full diagnostic value", Some(logger)).map { response =>
      assertEquals(response.result, "full diagnostic value")
      assert(logger.getOut().contains("full diagnostic value"))
    }
  }

  test("submission diagnostics name only the number of histories, never answers or identities") {
    import it.evadid.core.datastructures.language.{AppLanguage, LanguageMapContentId}
    import it.evadid.workbook.session.user.User
    import it.evadid.workbook.abstractions.InteractionFormat.TextInteractionFormat
    import it.evadid.workbook.elements.structure.Workbook
    import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
    import it.evadid.workbook.sync.{UpdateImportance, UsageContext}
    import it.evadid.workbook.sync.model.InteractionHistoryJson
    import it.evadid.workbook.history.{InteractionHistory, InteractionState}
    import it.evadid.workbook.session.{AllWorkbookInfo, SessionData, WorkbookConfig}
    val learner = User("private name", "private-id", "private@example.invalid")
    val history = InteractionHistoryJson.fromHistory(TextInteractionFormat, InteractionHistory.empty(TextInteractionFormat)
      .addState(InteractionState("private answer", UpdateImportance.MAJOR, Instant.now())))
    val workbook = Workbook(ElementId("workbook"), WorkbookMetadata(Set.empty, Set.empty, LanguageMapContentId("test/title"), LanguageConfig(List(AppLanguage.English))), Seq.empty)
    val session = SessionData(Instant.now(), Map(UsageContext("p", "workbook", learner.id).toSyncContext("a") -> history),
      learner, None, AllWorkbookInfo(workbook, WorkbookConfig(None), Map.empty))
    val logged = ExecutionCommand(SubmissionCommands.submitSessionCommand.name, writeJs(SubmissionCommands.SubmitSessionEvent(session)))
      .stripPrivacySensitiveInformation()
    assertEquals(logged.json, ujson.Obj("redacted" -> true, "histories" -> 1))
  }

  test("a mail response codec initializes independently of its command factory") {
    val response = MailCommands.SendMailResponse(None, sent = true)
    assertEquals(read[MailCommands.SendMailResponse](write(response)), response)
    assertEquals(UserCommands.authMailCommand.name, "auth-mail-request")
    assertEquals(MailCommands.sendMailCommand.name, "send-mail-request")
  }

  test("mail attachments cross the transport with file name, copyright and exact bytes only") {
    val bytes = Array[Byte](0, -1, 7, 42, -128, 127)
    val source = fileAt("https://example.invalid/private/dir/report.pdf", CopyrightInfo.fromAi, bytes)
    val request = MailCommands.SendMailRequest("student@example.org", "Subject", "Body", List(LoadedFile(source, bytes)))
    val json = write(request)
    assert(!json.contains("private/dir"))
    val restored = read[MailCommands.SendMailRequest](json)
    assertEquals(restored.copy(attachments = Nil), request.copy(attachments = Nil))
    val attachment = {
      assertEquals(restored.attachments.size, 1);
      restored.attachments.head
    }
    assert(attachment.isInstanceOf[NamedDataFileDescription])
    assertEquals(attachment.description.filenameWithExtension, "report.pdf")
    assertEquals(attachment.description.mediaType, None)
    assertEquals(attachment.description.copyrightInfo, CopyrightInfo.fromAi)
    assertEquals(attachment.data.toList, bytes.toList)
    val withoutAttachments = MailCommands.SendMailRequest("a@example.org", "S", "B", Nil)
    assertEquals(read[MailCommands.SendMailRequest](write(withoutAttachments)), withoutAttachments)
    intercept[Exception](read[MailCommands.SendMailRequest]("""{"recipientMail":"a@example.org","subject":"S","content":"B"}"""))
  }

  test("a data URL file crosses the transport nameless with its media type and without a duplicated payload") {
    val bytes = "Grüße".getBytes("UTF-8")
    val source = fileAt("data:text/plain;charset=utf-8;base64,R3LDvMOfZQ==", CopyrightInfo.unknownCopyrightInfo, bytes)
    val json = write[LoadedFile](LoadedFile(source, bytes))
    assert(!json.contains("data:"))
    assertEquals(json.split("R3LDvMOfZQ==", -1).length, 2)
    val restored = read[LoadedFile](json)
    assertEquals(restored.description.filenameWithExtension, "")
    assertEquals(restored.description.mediaType, Some("text/plain;charset=utf-8"))
    assertEquals(restored.fileDataAsUtf8String, "Grüße")
  }

  test("mail requests reject nameless attachments and names with control characters, when built and when read") {
    def named(name: String) = NamedDataFileDescription(name, Array[Byte](1), CopyrightInfo.unknownCopyrightInfo, None)

    def request(names: String*) = MailCommands.SendMailRequest("a@example.org", "S", "B", names.toList.map(named))

    assertEquals(intercept[IllegalArgumentException](request("a.txt", "")).getMessage,
      "Invalid mail request: attachment 2 has no file name.")
    assertEquals(intercept[IllegalArgumentException](request("data:text/plain,Hi")).getMessage,
      "Invalid mail request: attachment 1 has no file name.")
    assertEquals(intercept[IllegalArgumentException](request("evil.txt\r\nX-Injected: 1")).getMessage,
      "Invalid mail request: the file name of attachment 1 contains control characters.")
    val valid = write(request("a.txt"))
    for ((replacement, expected) <- List("\"\"" -> "has no file name", "\"tab\\tname.txt\"" -> "contains control characters")) {
      val error = intercept[Exception](read[MailCommands.SendMailRequest](valid.replace("\"a.txt\"", replacement)))

      def messages(e: Throwable): List[String] = Option(e).toList.flatMap(t => Option(t.getMessage).toList ++ messages(t.getCause))

      assert(messages(error).exists(_.contains(expected)), messages(error))
    }
  }

  test("an attachment with malformed Base64 data is rejected instead of silently altered") {
    val valid = write(MailCommands.SendMailRequest("a@example.org", "S", "B",
      List(NamedDataFileDescription("a.txt", Array[Byte](1, 2, 3), CopyrightInfo.unknownCopyrightInfo, None))))
    assert(valid.contains("\"AQID\""))
    intercept[Exception](read[MailCommands.SendMailRequest](valid.replace("\"AQID\"", "\"not base64!\"")))
  }

  test("a typed mail command preserves the response through the serialized transport") {
    val response = MailCommands.SendMailResponse(None, sent = true)
    val client = MailCommands.sendMailCommand.toLocalExecutionClient((_, _) => Future.successful(response))
    val request = MailCommands.SendMailRequest("student@example.org", "Subject", "Grüße", Nil)
    val command = ExecutionCommand(MailCommands.sendMailCommand.name, writeJs(request))
    client.executeResponse(BasicLogger(), command).map { transported =>
      val restored = read[ExecutionClientResponse](write(transported))
      assertEquals(restored.result.toOption.get.getAs[MailCommands.SendMailResponse], response)
    }
  }

  test("SQL editor responses round trip with their statuses named by literals") {
    import SqlEditorCommands.*
    assertEquals(Status.values.toList.map(write(_)), List("\"Ready\"", "\"Unreachable\"", "\"ConfigurationError\"", "\"QueryError\""))
    Status.values.foreach { status =>
      val response = Response(status, "message", List(Result(List("id"), List(List(Some("1"), None)), Some(1), truncated = true)),
        List(Table("t", List(Column("id", "INT", nullable = false, primaryKey = true)), List(ForeignKey("id", "u", "id")))), Some("schema"))
      assertEquals(read[Response](write(response)), response)
    }
  }
}
