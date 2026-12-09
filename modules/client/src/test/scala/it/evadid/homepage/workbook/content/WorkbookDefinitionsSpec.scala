package it.evadid.homepage.workbook.content

import it.evadid.core.datastructures.language.{AppLanguage, LanguageSelection}

import it.evadid.homepage.workbook.content.test.CreateTestWorkbook
import it.evadid.workbook.serialization.WorkbookElementFactory
import it.evadid.workbook.elements.structure.Workbook
import upickle.default.*
import munit.FunSuite
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.control.LanguageMapStorage
import it.evadid.core.datastructures.user.{AllUserInfo, UserConfig}
import it.evadid.workbook.session.{AllWorkbookInfo, SessionData}
import it.evadid.homepage.control.model.{AllDisplayInfo, FullInfo, HomepageInfo}
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.util.logging.BasicLogger
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.workbook.sync.UpdateImportance

class WorkbookDefinitionsSpec extends EditorDomSuite {
  private def submit[F <: it.evadid.workbook.abstractions.InteractionFormat](page: FullInfo, interaction: it.evadid.workbook.abstractions.WorkbookInteractionElement[F]): Unit =
    page.interactions.setStateFromUserInteraction(interaction, interaction.defaultValue, UpdateImportance.MAJOR)
  private def page(workbook: AllWorkbookInfo, user: AllUserInfo): FullInfo =
    FullInfo(HomepageInfo(LanguageSelection(AppLanguage.English, AppLanguage.Python), Some(workbook), Some(user), AllDisplayInfo(false, None), LanguageMapStorage.empty))
  private val factories = DigitalWorkbookCatalog.entries.flatMap(entry => entry.native.map(native => entry.id -> native.factory)) :+
    ("design" -> CreateTestWorkbook.apply)

  test("catalogue identifiers and native entry points are unique") {
    val entries = DigitalWorkbookCatalog.entries
    assertEquals(entries.map(_.id).distinct.size, entries.size)
    val native = entries.flatMap(_.native)
    assertEquals(native.map(_.containerId).distinct.size, native.size)
    assertEquals(native.map(_.page).distinct.size, native.size)
    native.foreach(entry => assertEquals(DigitalWorkbookCatalog.nativeWorkbook(entry.containerId), Some(entry)))
    assertEquals(DigitalWorkbookCatalog.nativeWorkbook("unknown"), None)
  }

  test("no two workbooks store exercises under the same key") {
    // Stored answers are found by key; a key two workbooks share would read one exercise's answers into another.
    val keys = factories.flatMap((name, factory) =>
      factory(null).createWorkbook.allInteractionsInThisInstance.map(_.keyForSerialization).distinct.map(_ -> name))
    val shared = keys.groupMap(_._1)(_._2).filter(_._2.size > 1)
    assertEquals(shared, Map.empty[String, Seq[String]])
  }

  factories.foreach { (name, factory) =>
    test(s"$name workbook definition has unique IDs and round-trips every format, re-serializing to identical JSON") {
      val workbook = factory(null).createWorkbook
      val ids = workbook.allChildrenFullSubtree.map(_.elementId)
      assert(ids.nonEmpty, workbook.workbookId)
      assertEquals(ids.distinct.size, ids.size, workbook.workbookId)
      // Answers are stored under these keys within the workbook; a duplicate would merge two exercises' answers.
      val storageKeys = workbook.allInteractionsInThisInstance.map(_.keyForSerialization)
      assertEquals(storageKeys.diff(storageKeys.distinct), Nil, workbook.workbookId)
      val json = write[Workbook](workbook)
      assertEquals(read[Workbook](json), workbook, workbook.workbookId)
      assertEquals(write[Workbook](read[Workbook](json)), json, "a stored definition is stable when saved again")
      assertEquals(readBinary[Workbook](writeBinary[Workbook](workbook)), workbook, workbook.workbookId)
      for serializer <- List(WorkbookElementFactory.serializerRefBasedJson, WorkbookElementFactory.serializerConstructorLike) do
        assertEquals(serializer.deserialize(serializer.serialize(workbook)), workbook, workbook.workbookId)
    }

    test(s"$name workbook info keeps its active section, which belongs to the restored workbook") {
      val info = factory(null).createEverything
      val restored = read[AllWorkbookInfo](write(info))
      assertEquals(restored, info)
      restored.config.activeSection.foreach(section => assert(restored.loadedWorkbook.sections.contains(section), section.elementId))
    }

    test(s"$name session file restores every interaction's answer into a fresh instance") {
      val studied = factory(null).createEverything
      val interactions = studied.loadedWorkbook.allContainedInteractionsById
      val user = AllUserInfo.createNewUser("Student", "catalogue@example.invalid", UserConfig(Nil, false))
      val studying = page(studied, user)
      // Each interaction's own default answer, submitted, exercises its real state and history codecs.
      interactions.values.foreach(interaction => submit(studying, interaction))
      val session = studying.homepageInfoNow().toSessionData(studying.interactions.info).get
      assertEquals(session.knownUsageData.size, interactions.size, "one history per interaction")
      val restored = read[SessionData](write(session))
      assertEquals(restored, session)
      val fresh = factory(null).createEverything
      val continuing = page(fresh, user)
      continuing.interactions.restoreHistories(BasicLogger(), restored.knownUsageData)
      fresh.loadedWorkbook.allContainedInteractionsById.foreach { (id, interaction) =>
        def submitted(history: it.evadid.workbook.history.InteractionHistory[?]): Set[(Any, Any)] =
          history.answerEvents.map(event => (event.newState: Any) -> event.updateImportance)
        assertEquals(submitted(continuing.interactions.currentHistory(interaction)), submitted(studying.interactions.currentHistory(interactions(id))), id)
        assert(continuing.interactions.currentHistory(interaction).answerEvents.exists(_.updateImportance == UpdateImportance.MAJOR), id)
      }
    }
  }
}
