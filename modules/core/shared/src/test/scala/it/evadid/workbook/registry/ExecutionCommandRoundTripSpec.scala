package it.evadid.workbook.registry

import it.evadid.workbook.interactions.programming.forms.{ProgramFormCommands, ShownCode}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{ShapeComparison, TurtleDrawingScenes}
import it.evadid.workbook.interactions.qr.EncodedQrCodes.encoded
import it.evadid.workbook.sync.Application
import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.session.user.UserId

import it.evadid.workbook.abstractions.ElementId

import it.evadid.workbook.registry.Commands
import it.evadid.workbook.registry.Commands.given
import it.evadid.workbook.sync.SQLCommands
import it.evadid.workbook.session.{MailCommands, SubmissionCommands}
import it.evadid.workbook.session.user.UserCommands
import it.evadid.workbook.session.share.{WorkbookShare, WorkbookShareCommands}
import it.evadid.workbook.interactions.gpt.LLMCommands
import it.evadid.workbook.interactions.sql.SqlEditorCommands
import it.evadid.workbook.interactions.qr.QrCommands
import it.evadid.vm.blocks.snap.{SnapBlockImage, SnapBlockRegion}
import it.evadid.vm.worker.WorkerCommands

import it.evadid.workbook.sync.remote.{HistoryQuery, HistoryRequest, RemoteCursor}
import it.evadid.workbook.sync.model.HistoryInformation

import it.evadid.core.datastructures.language.LanguageConfig

import it.evadid.workbook.interactions.gpt.chat.{Message, MessengerModel}
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.state.State
import it.evadid.workbook.session.user.{AllUserInfo, User, UserConfig, UserTokenInfo}
import it.evadid.workbook.session.user.UserTokenInfo.SignedToken
import it.evadid.vm.analysis.FlowchartGutter
import it.evadid.vm.execution.turtle.{TurtleCommand, TurtleGraphic}
import it.evadid.distribution.command.{ExecutionCommand, ExecutionCommandFactory}
import it.evadid.workbook.interactions.gpt.LlmConfiguration
import it.evadid.workbook.sync.destination.BackendDatabase
import it.evadid.workbook.sync.destination.DatabaseHistoryFormat
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.conversion.{ProgrammingStateConverter}
import it.evadid.vm.execution.python.PythonTurtleCalls
import it.evadid.vm.execution.{ExecutionOutcome, ProgramLogEvent, ProgramLogKind, ProgramStop}
import it.evadid.workbook.abstractions.InteractionFormat.TextInteractionFormat
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.interactions.sql.SqlDatabaseConfig
import it.evadid.workbook.sync.{EventSyncStrategy, SyncSuccess, UpdateImportance, UsageContext}
import it.evadid.workbook.sync.model.InteractionHistoryJson
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.{AnswerChangedEvent, EventId}
import it.evadid.workbook.interactions.qr.{QrCode, QrErrorCorrection}
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.session.{AllWorkbookInfo, SessionData, WorkbookConfig}
import it.evadid.core.datastructures.language.LanguageMapContentId
import munit.FunSuite
import scala.concurrent.{ExecutionContext, Future}
import it.evadid.vm.execution.{ExecutionLimits, ProgramRecording, ProgramRunRequest}
import upickle.default.*
import it.evadid.vm.conversion.dependencies.KnownDependencies
import java.time.{Duration, Instant, LocalDateTime, ZoneOffset}

/** Every registered command carries a representative request to its handler and its response back unchanged. */
class ExecutionCommandRoundTripSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val at = LocalDateTime.of(2026, 4, 2, 10, 15, 30, 123456789).toInstant(ZoneOffset.UTC)

  /** One registered command with a representative request and response. */
  private final case class Sample[I: ReadWriter, O: ReadWriter](factory: ExecutionCommandFactory[I, O], request: I, response: O) {
    def name: String = factory.name

    /** Sends the request through the command's local client and the real codecs, then checks both directions. */
    def roundTrip(): Future[Unit] = {
      val received = State(Vector.empty[I])
      val client = factory.toLocalExecutionClient((input, _) => {
        received.update(_ :+ input);
        Future.successful(response)
      })
      factory.sendCommandTo(client, request).map { reply =>
        assertEquals(received.now(), Vector(request), s"$name: the handler receives the exact request")
        assertEquals(reply.result, response, s"$name: the caller receives the exact response")
        assertEquals(reply.command.name, name)
        assertEquals(read[ExecutionCommand](write(reply.command)), reply.command, s"$name: the command survives its text form")
        assertEquals(read[I](reply.command.json), request)
      }
    }

    def command: ExecutionCommand = ExecutionCommand(name, writeJs(request))

    def localClient = factory.toLocalExecutionClient((_, _) => Future.successful(response))
  }

  private val user = AllUserInfo.createNewUser("Student", "student@example.invalid", UserConfig(Nil, false))
  private val signed = SignedToken(UserTokenInfo(user.user, at, at.plus(Duration.ofDays(1))), "signature")
  private val usage = UsageContext(Application.Edusquirrel, Some(WorkbookId("workbook")), user.user.id)
  private val key = usage.toSyncContext("answer_history")
  private val history = InteractionHistoryJson.fromHistory(TextInteractionFormat, InteractionHistory.empty(TextInteractionFormat)
    .addEvent(AnswerChangedEvent[TextInteractionFormat.type]("answer \"quoted\" 学校", at, UpdateImportance.MAJOR)))
  private val synced = SyncSuccess[EventId](Set(EventId.random()), Set.empty, Set(EventId.random()), Set.empty, at)
  private val removed = SyncSuccess.removed(Set(key)).copy(timestampCommitted = at)
  private val qr = QrCode.fromText("https://example.invalid/?q=1", QrErrorCorrection.Q, None, None).encoded
  private val snapElement = ProgrammingStateConverter.snapDocument("""<project name="demo"><scripts><script x="1"/></scripts></project>""")
    .toOption.get.root.element
  private val pythonProgram = ProgrammingState.fromRaw("helper(1)\nforward(10)\n", AppLanguage.Python,
    Set(KnownDependencies.turtle))
  private val drawn: Seq[TurtleCommand[Double]] = Seq(TurtleCommand.Color("red"), TurtleCommand.Write("a"), TurtleCommand.Forward(10.0))
  private val session = SessionData(at, Map(key -> history), user.user, Some(user.config), AllWorkbookInfo(
    Workbook(WorkbookId("workbook"), WorkbookMetadata(Set(user.user), Set.empty, LanguageMapContentId("workbook/title"), LanguageConfig(List(AppLanguage.English))), Seq.empty),
    WorkbookConfig(None), Map("section" -> 1.5)))

  private val share = WorkbookShare(WorkbookId("workbook"), user.user, User("Teacher", UserId("teacher-id"), "teacher@example.invalid"), at)

  private val samples: List[Sample[?, ?]] = List(
    Sample(UserCommands.loginCommand, UserCommands.LoginRequest(user.user.mail, Right(signed)),
      UserCommands.LoginResponse(userKnown = true, tokenValid = true, Some(user))),
    Sample(UserCommands.updateAccountCommand, UserCommands.UpdateAccountRequest(user), UserCommands.UpdateAccountResponse(true, Some(signed))),
    Sample(UserCommands.createAccountCommand, UserCommands.CreateAccountRequest(user), UserCommands.CreateAccountResponse(true, Some(signed))),
    Sample(UserCommands.authMailCommand, UserCommands.AuthMailRequest(user.user.mail), MailCommands.SendMailResponse(Some(user.user), sent = true)),
    Sample(UserCommands.teacherVerificationCommand, UserCommands.TeacherVerificationRequest("I teach at a school.", Nil),
      MailCommands.SendMailResponse(None, sent = true)),
    Sample(WorkbookShareCommands.shareCommand, WorkbookShareCommands.ShareRequest(WorkbookId("workbook"), "teacher@example.invalid"),
      WorkbookShareCommands.ShareOutcome.Shared(share)),
    Sample(WorkbookShareCommands.listCommand, WorkbookShareCommands.ListRequest(), Seq(share)),
    Sample(WorkbookShareCommands.revokeCommand, WorkbookShareCommands.RevokeRequest(WorkbookId("workbook"), share.teacher.id), true),
    Sample(WorkbookShareCommands.classCommand, WorkbookShareCommands.ClassRequest(WorkbookId("workbook"), Set(key.keyForSerialisation)),
      WorkbookShareCommands.ClassAnswers(Seq(share), HistoryInformation(Map(key -> history), Map.empty, Map.empty, Map.empty))),
    Sample(SQLCommands.bulkStoreToDbCommand, SQLCommands.BulkStoreToDbRequest(Vector(key, usage.toSyncContext("other")),
      Vector(history, history), BackendDatabase, DatabaseHistoryFormat.BlobFormat), synced),
    Sample(SQLCommands.fetchHistoryInformationCommand, SQLCommands.FetchHistoryInformationRequest(HistoryRequest(Seq(
      HistoryQuery.AllKnown(Set(key)), HistoryQuery.StoredSince(Map(key -> RemoteCursor("7"))),
      HistoryQuery.Details(Map(key -> history.eventIds))), Map(key -> history.eventIds)),
      EventSyncStrategy.SYNC_SETTLED, BackendDatabase, DatabaseHistoryFormat.RelationalFormat),
      HistoryInformation(Map(key -> history), Map(key -> history), Map(key -> history.metadata), Map(key -> RemoteCursor("8")))),
    Sample(SQLCommands.deleteHistoryEventsCommand, SQLCommands.DeleteHistoryEventsRequest(Map(key -> history.eventIds), BackendDatabase,
      DatabaseHistoryFormat.BlobFormat), SyncSuccess.removed(history.eventIds)),
    Sample(MailCommands.sendMailCommand, MailCommands.SendMailRequest("teacher@example.invalid", "Subject: Grüße", "Line 1\nLine 2", Nil),
      MailCommands.SendMailResponse(None, sent = true)),
    Sample(SubmissionCommands.submitSessionCommand, SubmissionCommands.SubmitSessionEvent(session),
      SubmissionCommands.SubmitSessionResponse(submittedInteractions = 1, confirmationSent = true)),
    Sample(LLMCommands.messageHistoryCompletionCommand, LLMCommands.MessageHistoryCompletionRequest.of("{\"task\":\"t\"}", "system",
      Some(LlmConfiguration("https://llm.example", "model", Some("key"), Some(256))), user = Some(User("Local Learner", UserId("local-id"), "local@example.invalid"))), "{\"hints\":[]}"),
    Sample(SqlEditorCommands.execute, SqlEditorCommands.Request(SqlDatabaseConfig("school_exercises"), Some("SELECT name FROM pupil;")),
      SqlEditorCommands.Response(SqlEditorCommands.Status.Ready, "", Seq(SqlEditorCommands.Result(Seq("name"), Seq(Seq(Some("Ada"), None)))),
        Seq(SqlEditorCommands.Table("pupil", Seq(SqlEditorCommands.Column("name", "VARCHAR", nullable = true, primaryKey = false)), Nil)))),
    Sample(WorkerCommands.health, WorkerCommands.HealthRequest(), WorkerCommands.HealthResult("edusquirrel-worker", Seq("worker.health"))),
    Sample(WorkerCommands.loadPython, WorkerCommands.LoadPythonRequest(), true),
    Sample(WorkerCommands.parseSnapXml, WorkerCommands.ParseSnapXmlRequest("<project name=\"demo\"/>", "project"), Seq(snapElement)),
    Sample(WorkerCommands.flowchart, WorkerCommands.FlowchartRequest(AppLanguage.Python, "if x:\n    y = 1\n"),
      FlowchartGutter.of(AppLanguage.Python, "if x:\n    y = 1\nelse:\n    y = 2\n")),
    Sample(WorkerCommands.programAnalysis, WorkerCommands.ProgramAnalysisRequest(pythonProgram),
      ProgramAnalysis.of(pythonProgram)),
    Sample(WorkerCommands.conversionAnalysis, WorkerCommands.ConversionAnalysisRequest(pythonProgram, Seq(AppLanguage.Java, AppLanguage.Python)),
      ProgrammingStateConverter.conversionAnalysis(pythonProgram, Seq(AppLanguage.Java, AppLanguage.Python))),
    Sample(ProgramFormCommands.shownCode, ProgramFormCommands.ShownCodeRequest(pythonProgram, AppLanguage.Python, whole = true),
      ShownCode.project(pythonProgram, AppLanguage.Python)),
    Sample(ProgramFormCommands.blockImage, ProgramFormCommands.BlockImageRequest("<project/>", AppLanguage.German),
      SnapBlockImage("<svg/>", 20, 10, Vector(SnapBlockRegion(1, left = 0, top = 0.5, width = 1, height = 0.5)))),
    Sample(ProgramFormCommands.drawing, ProgramFormCommands.DrawingRequest(pythonProgram), TurtleDrawingScenes.drawingScene(drawn).left.map(_.text)),
    Sample(ProgramFormCommands.drawingComparison, ProgramFormCommands.DrawingComparisonRequest(TurtleGraphic(drawn),
      TurtleGraphic(drawn), ShapeComparison()), TurtleDrawingScenes.assess(TurtleGraphic(drawn), TurtleGraphic(drawn), ShapeComparison()).left.map(_.text)),
    Sample(QrCommands.calculateQrCode, QrCommands.CalculateQrCodeRequest("https://example.invalid/?q=1", QrErrorCorrection.Q),
      QrCommands.CalculateQrCodeResult(qr, qr.modules)),
    Sample(WorkerCommands.runPython, WorkerCommands.RunPythonRequest("forward(n)", Map("n" -> ujson.Num(10)), Seq("numpy"),
      turtleCalls = PythonTurtleCalls.Traced), WorkerCommands.RunPythonResult(ujson.Obj("done" -> true), Seq(
      ProgramLogEvent(Instant.parse("2026-11-29T10:00:00.123456789Z"), ProgramLogKind.Output, "ok\n"),
      ProgramLogEvent(Instant.parse("2026-11-29T10:00:00.123456789Z"), ProgramLogKind.Call, "Turtle -> forward(10)")))),
    Sample(WorkerCommands.runProgram, WorkerCommands.RunProgramRequest(pythonProgram,
      ProgramRunRequest(limits = ExecutionLimits(maxRecordedSteps = 10), recording = ProgramRecording.Steps, stop = ProgramStop.Limits)),
      WorkerCommands.RunProgramResult.Ran(Seq(ProgramLogEvent(Instant.parse("2026-11-29T10:00:00.123456789Z"), ProgramLogKind.Output, "ok\n")), ExecutionOutcome.LimitExceeded))
  )

  test("every registered command has a sample, and names resolve to their own factory") {
    assertEquals(samples.map(_.name).sorted, Commands.registry.commands.map(_.name).sorted)
    samples.foreach(sample => assertEquals(Commands.registry.forName(sample.name).map(_.name), Some(sample.name)))
    assertEquals(Commands.registry.forName("unknown-command"), None)
  }

  samples.foreach { sample =>
    test(s"${sample.name} carries its request to the handler and its response back unchanged") {
      sample.roundTrip()
    }
  }

  test("a command is only accepted by the client of its own factory") {
    val clients = samples.map(sample => sample.name -> sample.localClient)
    samples.foreach { sample =>
      assertEquals(clients.filter(_._2.canExecuteCommand(sample.command)).map(_._1), List(sample.name))
    }
  }

  test("log copies of every command are valid JSON, stable when stripped again, and leave the command unchanged") {
    samples.foreach { sample =>
      val command = sample.command
      val before = write(command)
      val logged = command.stripPrivacySensitiveInformation()
      assertEquals(logged.name, sample.name)
      assertEquals(read[ExecutionCommand](write(logged)), logged)
      assertEquals(logged.stripPrivacySensitiveInformation(), logged, sample.name)
      assertEquals(write(command), before, s"${sample.name}: stripping a log copy never changes the command itself")
    }
  }

  test("audit copies of every command are valid JSON and leave the command unchanged; feedback audits keep the request without its API key") {
    samples.foreach { sample =>
      val before = write(sample.command)
      val audited = sample.command.forCommandLog()
      assertEquals(read[ExecutionCommand](write(audited)), audited, sample.name)
      assertEquals(write(sample.command), before, sample.name)
    }
    val feedback = LLMCommands.MessageHistoryCompletionRequest.of("{\"task\":\"t\"}", "system", Some(LlmConfiguration("https://llm.example", "model", Some("private-key"))))
    val audited = ExecutionCommand(LLMCommands.messageHistoryCompletionCommand.name, writeJs(feedback)).forCommandLog().json
    assertEquals(read[LLMCommands.MessageHistoryCompletionRequest](audited), feedback.copy(llmConfiguration = feedback.llmConfiguration.map(_.copy(apiKey = None))))
    assert(!write(audited).contains("private-key"))
  }
}
