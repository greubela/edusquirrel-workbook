package it.evadid.homepage.control.info

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.LanguageSelection

import it.evadid.core.datastructures.language.LanguageConfig

import it.evadid.workbook.sync.model.InteractionHistoryJson
import it.evadid.workbook.session.{AllWorkbookInfo, SessionData, WorkbookConfig}
import it.evadid.core.datastructures.file.LoadedFile
import it.evadid.core.datastructures.language.{AppLanguage, LanguageMapContentId}
import it.evadid.core.datastructures.language.control.LanguageMapStorage
import it.evadid.workbook.session.user.{AllUserInfo, UserConfig}
import it.evadid.homepage.control.model.*
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.sync.UpdateImportance
import scala.concurrent.{ExecutionContext, Future}
import upickle.default.*
import it.evadid.homepage.control.RecordingLoggers
import it.evadid.homepage.control.RecordingLoggers.recovered
import it.evadid.core.util.logging.BasicLogger

/** A downloaded session file brings the learner back to the same workbook with the same answers. */
class SessionDataRoundTripSpec extends EditorDomSuite {
  private given ExecutionContext = ExecutionContext.global

  private val user = AllUserInfo.createNewUser("Student", "session@example.invalid", UserConfig(Nil, false))

  /** A fresh instance of a workbook definition, as each page load creates. */
  private def workbook(id: String, interactions: String*): AllWorkbookInfo = {
    val section = WorkbookSection(ElementId("section"), WorkbookSectionMetadata(LanguageMapContentId("spec/section")), interactions.map(id => TextInteraction(ElementId(id))))
    val book = Workbook(WorkbookId(id), WorkbookMetadata(Set.empty, Set.empty, LanguageMapContentId("spec/title"), LanguageConfig(Seq(AppLanguage.English))), Seq(section))
    AllWorkbookInfo(book, WorkbookConfig(Some(section)), Map.empty)
  }

  private def client(open: Option[AllWorkbookInfo], loggers: RecordingLoggers = RecordingLoggers()): FullInfo =
    FullInfo(HomepageInfo(LanguageSelection(AppLanguage.English, AppLanguage.Python), open, Some(user), AllDisplayInfo(false, None), LanguageMapStorage.empty), loggers.info)

  /** The answers of the page's open workbook. */
  private def answers(page: FullInfo): Map[String, String] =
    page.current.workbookInfo.get.loadedWorkbook.allContainedInteractionsById.map((id, interaction) =>
      id.text -> page.interactions.currentValue(interaction).toString)

  private def answer(page: FullInfo, id: String, value: String): Unit =
    page.interactions.setStateFromUserInteraction(
      page.current.workbookInfo.get.loadedWorkbook.allContainedInteractionsById(ElementId(id)).asInstanceOf[TextInteraction], value, UpdateImportance.MAJOR)

  /** The text a download writes: answers of `id`'s interactions `first` and `second`. */
  private def downloaded(id: String = "workbook/part-1"): String = {
    val studied = client(Some(workbook(id, "first", "second")))
    answer(studied, "first", "my first answer")
    answer(studied, "second", "my second answer")
    val session = studied.homepageInfoNow().toSessionData(studied.interactions.info).get
    assert(!write(session).contains("signedBackendToken\":{"), "credentials are not exported")
    write(session)
  }

  test("an open instance of the same workbook is kept and receives the answers") {
    val file = downloaded()
    val open = workbook("workbook/part-1", "first", "second")
    val restoredClient = client(Some(open))
    answer(restoredClient, "second", "a newer local answer")
    restoredClient.userSessionControl.continueWithSession(read[SessionData](file)).map { _ =>
      assert(restoredClient.current.workbookInfo.get.loadedWorkbook eq open.loadedWorkbook)
      assertEquals(answers(restoredClient)("first"), "my first answer")
      assertEquals(answers(restoredClient)("second"), "a newer local answer", "the newest answer stays current")
      assertEquals(restoredClient.interactions.currentHistory(open.loadedWorkbook.allContainedInteractionsById(ElementId("second"))).answerEvents
        .map(_.newState.toString), Set("my second answer", "a newer local answer"))
    }
  }

  test("answers never leak into another open workbook that reuses the element ids") {
    val other = workbook("workbook/part-2", "first", "second")
    val restoredClient = client(Some(other))
    val otherAnswers = restoredClient.interactions.info
    restoredClient.userSessionControl.continueWithSession(read[SessionData](downloaded())).map { _ =>
      assertEquals(restoredClient.current.workbookInfo.get.loadedWorkbook.workbookId, ElementId("workbook/part-1"))
      assertEquals(answers(restoredClient), Map("first" -> "my first answer", "second" -> "my second answer"))
      assert(other.loadedWorkbook.allContainedInteractionsById.values.forall(interaction =>
        !restoredClient.interactions.info.contains(interaction) && otherAnswers.historyOf(interaction).answerEvents.forall(_.newState.toString == "")))
    }
  }

  test("a workbook restores only its own histories, and an unreadable one does not hide the others") {
    val session = read[SessionData](downloaded())
    val firstKey = session.knownUsageData.keys.find(_.keyForSerialisation == "first_history").get
    val broken = session.copy(knownUsageData = session.knownUsageData.updated(firstKey,
      InteractionHistoryJson(session.knownUsageData(firstKey).format, "{\"not\": \"a history\"}")))
    val target = client(Some(workbook("workbook/part-1", "first", "second")))
    val logger = BasicLogger()
    target.interactions.restoreHistories(logger, broken.knownUsageData)
    assertEquals(answers(target), Map("first" -> "", "second" -> "my second answer"))
    assert(recovered(logger, "Discarded the stored history of first_history"), logger.getOut())
    val elsewhere = client(Some(workbook("workbook/part-2", "first", "second")))
    elsewhere.interactions.restoreHistories(BasicLogger(), session.knownUsageData)
    assertEquals(answers(elsewhere), Map("first" -> "", "second" -> ""))
  }

  test("the file name has no path separators and a file that is not a session fails the import") {
    val session = read[SessionData](downloaded("course/unit\\one"))
    assert(session.fileName.endsWith("_course_unit_one.eva"), session.fileName)
    assert(!session.fileName.exists(c => c == '/' || c == '\\'), session.fileName)
    val file = new LoadedFile {
      def description = null

      def data = "{\"not\": \"a session\"}".getBytes("UTF-8")

      override def toString = "spec file"
    }
    client(None).userSessionControl.tryContinueWithSessionFile(file).failed.map(error => assert(error != null))
  }

  test("a malformed session file is ignored with a warning and leaves the page, its user and its answers unchanged") {
    val file = downloaded()
    val json = ujson.read(file).obj

    def replaced(field: String, value: ujson.Value) = ujson.write(ujson.Obj.from(json.map((key, old) => key -> (if key == field then value else old))))

    val malformed = Seq("", "{not json", "null", "[]", "{}", file.take(file.length / 2), replaced("userInfo", ujson.Null),
      replaced("workbookInfo", ujson.Null), replaced("knownUsageData", ujson.Str("histories")), replaced("timestampStorage", ujson.Num(1)),
      replaced("workbookInfo", ujson.Obj("unknown" -> "workbook")))
    malformed.foldLeft(Future.unit) { (before, text) =>
      before.flatMap { _ =>
        val loggers = RecordingLoggers()
        val page = client(Some(workbook("workbook/part-1", "first", "second")), loggers)
        answer(page, "first", "kept")
        val session = page.interactions.info.session
        val upload = new LoadedFile {
          def description = null

          def data = text.getBytes("UTF-8")

          override def toString = "malformed session file"
        }
        page.userSessionControl.tryContinueWithSessionFile(upload).failed.map { _ =>
          assert(recovered(loggers.content, "The selected file is not a readable session file"), s"$text: ${loggers.content.getOut()}")
          assertEquals(page.current.userInfo, Some(user), text)
          assertEquals(page.current.workbookInfo.map(_.loadedWorkbook.workbookId), Some(WorkbookId("workbook/part-1")), text)
          assertEquals(page.interactions.info.session, session, s"$text: the answers are not replaced")
          assertEquals(answers(page), Map("first" -> "kept", "second" -> ""), text)
        }
      }
    }
  }
}
