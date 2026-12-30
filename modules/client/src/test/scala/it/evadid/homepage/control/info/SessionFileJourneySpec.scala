package it.evadid.homepage.control.info

import it.evadid.core.util.TestResults.orFail
import it.evadid.workbook.abstractions.WorkbookId

import it.evadid.workbook.support.OfflineController
import it.evadid.vm.execution.StaticRuns.*

import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeTarget

import it.evadid.workbook.abstractions.ElementId

import it.evadid.workbook.interactions.programming.ProgrammingExercise

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.LanguageSelection

import it.evadid.core.datastructures.language.LanguageConfig

import it.evadid.workbook.session.{AllWorkbookInfo, SessionData, WorkbookConfig}
import it.evadid.core.datastructures.file.LoadedFile
import it.evadid.core.datastructures.language.{AppLanguage, LanguageMapContentId}
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.core.datastructures.language.control.LanguageMapStorage
import it.evadid.workbook.session.user.{AllUserInfo, UserConfig}
import it.evadid.homepage.control.model.*
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.core.util.browser.DownloadToDisc
import it.evadid.core.util.logging.BasicLogger
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.sync.UpdateImportance
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.scalajs.js
import it.evadid.workbook.content.CreateMonksWorkbook

/** A learner downloads their session and continues it elsewhere through the same entry points the page uses. */
class SessionFileJourneySpec extends EditorDomSuite {
  private given ExecutionContext = ExecutionContext.global

  private val user = AllUserInfo.createNewUser("Student", "journey@example.invalid", UserConfig(Nil, false))
  private val square = TurtleGraphic.TurtleGraphicProgram(
    ProgrammingState.fromRaw("for _ in range(4):\n    forward(20)\n    left(90)\n", Python, ProgrammingExercise.defaultDependencies).toBeExpression.startupTurtleRun.completedCommands)
  /** A square drawn by a reporter and a predicate. */
  private val program = ProgrammingState.fromRaw("def side(n: float) -> float:\n    return n * 4\n\ndef more(i: float) -> bool:\n" +
    "    return i < 4\n\ni = 0\nwhile more(i):\n    forward(side(5))\n    left(90)\n    i = i + 1\n", Python,
    ProgrammingExercise.defaultDependencies)

  private def workbook(): AllWorkbookInfo = {
    val interactions = List(ProgrammingExercise.recreateTurtleShape(ElementId("square"), ProgrammingState.fromRaw("pass\n", Python), ShapeTarget.Drawing(square)), TextInteraction(ElementId("note")))
    val section = WorkbookSection(ElementId("section"), WorkbookSectionMetadata(LanguageMapContentId("journey/section")), interactions)
    AllWorkbookInfo(Workbook(WorkbookId("journey/workbook"), WorkbookMetadata(Set.empty, Set.empty, LanguageMapContentId("journey/title"),
      LanguageConfig(Seq(AppLanguage.English))), Seq(section)), WorkbookConfig(Some(section)), Map.empty)
  }

  private def client(open: Option[AllWorkbookInfo], signedIn: Option[AllUserInfo]): FullInfo =
    FullInfo(HomepageInfo(LanguageSelection(AppLanguage.English, AppLanguage.Python), open, signedIn, AllDisplayInfo(false, None), LanguageMapStorage.empty))

  private def interaction(info: FullInfo, id: String) = info.current.workbookInfo.get.loadedWorkbook.allContainedInteractionsById(ElementId(id))

  /** Runs `download` and returns the file name and text the page would hand to the browser. */
  private def captureDownload(download: => Unit): Future[(String, String)] = {
    val url = js.Dynamic.global.URL
    val (create, revoke) = (url.createObjectURL, url.revokeObjectURL)
    val anchor = js.Dynamic.global.window.HTMLAnchorElement.prototype
    val click = anchor.click
    val blob = Promise[js.Dynamic]()
    val name = Promise[String]()
    url.updateDynamic("createObjectURL")(((value: js.Dynamic) => {
      blob.trySuccess(value);
      "blob:session"
    }): js.Function1[js.Dynamic, String])
    url.updateDynamic("revokeObjectURL")(((_: String) => ()): js.Function1[String, Unit])
    anchor.updateDynamic("click")((((self: js.Dynamic) => {
      name.trySuccess(self.download.asInstanceOf[String]);
      ()
    }): js.ThisFunction0[js.Dynamic, Unit]))
    try download finally {
      url.updateDynamic("createObjectURL")(create)
      url.updateDynamic("revokeObjectURL")(revoke)
      anchor.updateDynamic("click")(click)
    }
    for {
      file <- name.future
      content <- blob.future.flatMap(value => value.applyDynamic("text")().asInstanceOf[js.Promise[String]].toFuture)
    } yield file -> content
  }

  private def uploaded(content: String): LoadedFile = new LoadedFile {
    def description = null

    def data = content.getBytes("UTF-8")

    override def toString = "uploaded session file"
  }

  test("a downloaded session file continues in a fresh page with nobody signed in: user, workbook, answers and grading") {
    val first = client(Some(workbook()), Some(user))
    val answer: ProgrammingState = program.toSnapStructured
    first.interactions.setStateFromUserInteraction(interaction(first, "square").asInstanceOf[ProgrammingExercise],
      answer, UpdateImportance.MAJOR)
    first.interactions.setStateFromUserInteraction(interaction(first, "note").asInstanceOf[TextInteraction], "my reasoning", UpdateImportance.MAJOR)
    val logger = BasicLogger()
    captureDownload(WorkbookUserDataAnalyzer().downloadAllData(logger, DownloadToDisc(logger), first.homepageInfoNow(), first.interactions.info)).flatMap { (name, content) =>
      assert(name.endsWith("_journey_workbook.eva") && name.contains(user.user.id.text), name)
      assert(!content.contains("signedBackendToken\":{"), "the file holds no credentials")
      val second = client(None, None)
      second.userSessionControl.tryContinueWithSessionFile(uploaded(content)).flatMap { _ =>
        assertEquals(second.current.userInfo.map(_.user.id), Some(user.user.id), "the session's user is registered locally")
        assertEquals(second.current.workbookInfo.map(_.loadedWorkbook.workbookId), Some(WorkbookId("journey/workbook")))
        val restored = interaction(second, "square").asInstanceOf[ProgrammingExercise]
        assertEquals(second.interactions.currentValue(restored), answer)
        assertEquals(second.interactions.currentValue(interaction(second, "note").asInstanceOf[TextInteraction]), "my reasoning")
        OfflineController.checked(second.interactions.feedback(restored)).map { graded =>
            assertEquals(graded.testsWithResults.head.verdict, Some(Verdict.Correct), "the restored reporter answer still draws the square")
            List(Python, Java).foreach { language =>
              val converted = ProgrammingStateConverter.convertToLanguage(second.interactions.currentValue(restored), language).toOption.get
              assertEquals(converted.toBeExpression.startupTurtleRun.completedCommands, square.toTurtleProgram.toList, language.toString)
            }
          }
      }
    }
  }

  test("uploading a file that is not a session leaves the page unchanged") {
    val page = client(Some(workbook()), Some(user))
    page.userSessionControl.tryContinueWithSessionFile(uploaded("PK\u0003\u0004 not a session")).failed.map { _ =>
      assertEquals(page.current.userInfo.map(_.user.id), Some(user.user.id))
      assertEquals(page.current.workbookInfo.map(_.loadedWorkbook.workbookId), Some(WorkbookId("journey/workbook")))
    }
  }
  test("a monk programming history keeps its submitted answers through restore, edit and export") {
    import it.evadid.workbook.abstractions.InteractionFormat.ProgrammingExerciseFormat
    import it.evadid.workbook.history.InteractionHistory
    import it.evadid.workbook.history.events.AnswerChangedEvent
    import it.evadid.workbook.sync.model.InteractionHistoryJson
    import java.time.Instant

    // One exercise: every live one continuing from the deployed session is GdpDeployedSessionSpec's.
    val id = "monks-e1"
    val submittedAt = Instant.parse("2026-12-01T10:00:00Z")
    val deployed = js.Dynamic.global.require("fs").readFileSync(
        "modules/core/shared/src/test/resources/gdp-deployed/samples/TurtleRecreateShapeInteractionFormat.json", "utf8")
      .asInstanceOf[String]
    val current = Seq(program, program.toSnapStructured).map { submitted =>
      val history = InteractionHistory.empty(ProgrammingExerciseFormat)
        .addEvent(AnswerChangedEvent[ProgrammingExerciseFormat.type](submitted, submittedAt, UpdateImportance.MAJOR))
      InteractionHistoryJson.fromHistory(ProgrammingExerciseFormat, history).serialized
    }
    (current :+ deployed).foreach { text =>
      val page = client(None, Some(user))
      page.workbookNavigationControl.changeWorkbook(Some(
        CreateMonksWorkbook().createEverything))
      val received = InteractionHistoryJson.deserialize(text)
      // Superseded DEFAULT answers are initial placeholders, not submitted solutions.
      val original = received.typedAs(ProgrammingExerciseFormat).orFail.cleanedHistory()
      val logger = BasicLogger()
      val task = interaction(page, id).asInstanceOf[ProgrammingExercise]
      page.interactions.restoreHistory(logger, task, received)
      assertEquals(Some(page.interactions.currentValue(task)), original.latestAnswer.map(_.value), id)

      val edited = ProgrammingState.fromRaw("forward(29)\n", Python, ProgrammingExercise.defaultDependencies)
      page.interactions.setStateFromUserInteraction(task, edited, UpdateImportance.MAJOR)
      val exported = InteractionHistoryJson.fromHistory(task.interactionFormat, page.interactions.currentHistory(task))
      val saved = InteractionHistoryJson.deserialize(exported.serialized).typedAs(ProgrammingExerciseFormat).orFail
      assert(original.events.values.subsetOf(saved.events.values), clues(id,
        original.events.values.diff(saved.events.values).toSeq.map(event => (event.eventId, event.getClass.getSimpleName, event.timestamp)),
        original.events.ids.diff(saved.events.ids)))
      assertEquals(saved.latestAnswer.map(_.value), Some(edited), s"$id saves the edit")
      assertEquals(task.keyForSerialization, id + "_history")
      assertEquals(saved.format.persistedName, "ProgrammingExerciseFormat")
    }
  }

  test("the existing session recovery restores live monk answers without reading obsolete exercise definitions") {
    val first = client(None, Some(user))
    val current = CreateMonksWorkbook().createEverything
    first.workbookNavigationControl.changeWorkbook(Some(current))
    val task = interaction(first, "monks-e1").asInstanceOf[ProgrammingExercise]
    val answer = ProgrammingState.fromRaw("forward(17)\n", Python, ProgrammingExercise.defaultDependencies)
    first.interactions.setStateFromUserInteraction(task, answer, UpdateImportance.MAJOR)
    val session = first.homepageInfoNow().toSessionData(first.interactions.info).get.withoutCredentials
    val saved = upickle.default.writeJs(session)

    def replacing(json: ujson.Value, key: String, value: ujson.Value): ujson.Value =
      ujson.Obj.from(json.obj.toMap.updated(key, value))

    val info = saved("workbookInfo")
    val graph = info("loadedWorkbook")
    val definitions = graph("elements").arr.toVector.map { definition =>
      if definition("elementId").str != "monks-e1" then definition
      else replacing(replacing(definition, "$type", ujson.Str("TurtleRecreateShapeInteraction")),
        "allConstructorFields", ujson.Obj("deployedDefinitionIsNotRead" -> true))
    }
    val obsoleteGraph = replacing(graph, "elements", ujson.Arr.from(definitions))
    val text = ujson.write(replacing(saved, "workbookInfo", replacing(info, "loadedWorkbook", obsoleteGraph)))
    // The saved definition reads with the obsolete exercise as an unreadable element; the session continues in the
    // current definition.
    assert(it.evadid.workbook.elements.display.UnreadableElement.in(upickle.default.read[SessionData](text).workbookInfo.loadedWorkbook)
      .exists(_.elementId.text == "monks-e1"))

    val second = client(None, None)
    second.userSessionControl.tryContinueWithSessionFile(uploaded(text)).map { _ =>
      assertEquals(second.current.workbookInfo.map(_.loadedWorkbook.workbookId), Some(current.loadedWorkbook.workbookId))
      val restored = interaction(second, "monks-e1").asInstanceOf[ProgrammingExercise]
      assertEquals(restored.keyForSerialization, "monks-e1_history")
      assertEquals(second.interactions.currentValue(restored), answer)
    }
  }

}
