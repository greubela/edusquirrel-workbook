package it.evadid.homepage.control.change

import it.evadid.core.util.browser.Polling.pollUntil
import it.evadid.core.util.logging.derived.ConsoleLogger
import it.evadid.workbook.abstractions.InteractionEditorLabel

import it.evadid.core.datastructures.language.LanguageSelection

import it.evadid.core.datastructures.language.{AppLanguage, LanguageMapContentId}
import it.evadid.core.datastructures.language.control.LanguageMapStorage
import it.evadid.core.datastructures.language.serialization.LanguageMapInputSource
import it.evadid.core.datastructures.language.serialization.LanguageMapInputSource.EvaDirectorySource
import it.evadid.homepage.control.{FakeStaticSite, QuietLoggers}
import it.evadid.homepage.workbook.syncDestination.{InMemoryIndexedDb, LocalIndexedDbStorageSyncHandler}
import scala.scalajs.js
import it.evadid.homepage.control.model.{AllDisplayInfo, FullInfo, HomepageInfo}
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import scala.concurrent.{ExecutionContext, Future}
import com.raquo.airstream.ownership.ManualOwner
import com.raquo.airstream.state.Var

/** Language maps load from the site's resource files into the page state, which the text signals then show. */
class LanguageMapStorageControlSpec extends EditorDomSuite {
  private given ExecutionContext = ExecutionContext.global

  private val site = FakeStaticSite()

  override def beforeEach(context: BeforeEach): Unit = site.install()

  override def afterEach(context: AfterEach): Unit = site.uninstall()

  private def page() =
    FullInfo(HomepageInfo(LanguageSelection(AppLanguage.English, AppLanguage.Python), None, None, AllDisplayInfo(false, None), LanguageMapStorage.empty), QuietLoggers.info)

  private def text(info: FullInfo, id: String): String =
    info.signals.textSignal(LanguageMapContentId(id)).observe(using ManualOwner()).now()

  test("a full startup loads the default EVA maps and Snap translations, in every language they provide") {
    val info = page()
    assert(text(info, InteractionEditorLabel.MailEditor("Title").fullId).contains("Language data loading"))
    info.contentControl.languageStorage.ensureStartup().map { _ =>
      assertEquals(text(info, InteractionEditorLabel.MailEditor("Title").fullId), "Mail Simulator")
      info.displayControl.changeHumanLanguage(AppLanguage.German)
      assertEquals(text(info, InteractionEditorLabel.MailEditor("Title").fullId), "Mail-Simulator")
      val requested = site.requested.now()
      assert(requested.contains("/resources/languageMaps/eva/interactionEditor/map-de.json"), requested.take(5).toString)
      assert(requested.exists(_.endsWith("/locale/lang-de.js")), "Snap's own translations are loaded too")
      assert(info.homepageInfoNow().languageMapStore.loadedSources.nonEmpty)
    }
  }

  test("the texts the page shows appear before the other language maps are loaded") {
    val info = page()
    val stores = Var(Vector.empty[LanguageMapStorage])
    info.homepage.signal.map(_.languageMapStore).distinct.foreach(store => stores.update(_ :+ store))(using ManualOwner())
    info.contentControl.languageStorage.ensureStartup().map { _ =>
      def groups(store: LanguageMapStorage) = store.languageMaps.keySet.map(_.languageMapId)
      val loaded = stores.now().map(groups).filter(_.nonEmpty)
      val shown = info.homepageInfoNow().shownLanguageMaps.map(_.toLowerCase)
      assertEquals(loaded.headOption, Some(shown))
      assert(loaded.last.size > shown.size, "the other maps follow")
    }
  }

  test("sources already loaded are not fetched again; unreadable sources are skipped") {
    val info = page()
    val storage = info.contentControl.languageStorage
    val factory = info.contentControl.fileFactory

    def directory(name: String) = LanguageMapInputSource.forEvaLanguageMapFiles(ConsoleLogger("LanguageMapStorageControlSpec"), Set(
      EvaDirectorySource(name, factory.relativeToTechnicalResources(s"/languageMaps/eva/$name"), Set("en"))))

    val login = directory("login")
    for {
      _ <- storage.ensureLanguageSourceLoaded(login)
      first = site.requested.now()
      _ <- storage.ensureLanguageSourceLoaded(login)
      second = site.requested.now()
      _ <- storage.ensureLanguageSourcesLoaded(List(directory("noSuchWorkbook")))
    } yield {
      assertEquals(first, Vector("/resources/languageMaps/eva/login/map-en.json"))
      assertEquals(second, first, "a loaded source is not requested again")
      assert(site.requested.now().last.contains("noSuchWorkbook"))
      assert(info.homepageInfoNow().languageMapStore.languageMaps.keys.exists(_.fullId.startsWith("login/")))
    }
  }

  test("a malformed language cache is ignored: the maps load from the site and other cached data stays") {
    val cache = LocalIndexedDbStorageSyncHandler.instanceForCaching
    // The cache's key, as its typed destination writes it.
    val key = upickle.default.write("tripleCache")
    val malformed: Seq[js.Any] = Seq(js.Dynamic.literal(id = key, value = "{broken"),
      js.Dynamic.literal(id = key, value = "null"), js.Dynamic.literal(id = key), js.Dynamic.literal(id = key, value = 3))
    malformed.foldLeft(Future.unit) { (before, record) =>
      before.flatMap(_ => InMemoryIndexedDb.installedDuring { db =>
        db.put(cache.dbName, cache.storeName, key, record)
        db.put(cache.dbName, cache.storeName, "edusquirrel-session", js.Dynamic.literal(id = "edusquirrel-session", value = "unrelated"))
        val info = page()
        info.contentControl.languageStorage.ensureStartup().flatMap { _ =>
          val clue = js.JSON.stringify(record)
          assertEquals(text(info, InteractionEditorLabel.MailEditor("Title").fullId), "Mail Simulator", clue)
          assertEquals(db.records(cache.dbName, cache.storeName)("edusquirrel-session").asInstanceOf[js.Dynamic].value.asInstanceOf[String], "unrelated", clue)
          // The loaded maps replace the malformed cache.
          pollUntil(js.typeOf(db.records(cache.dbName, cache.storeName)(key).asInstanceOf[js.Dynamic].value) == "string" &&
            db.records(cache.dbName, cache.storeName)(key).asInstanceOf[js.Dynamic].value.asInstanceOf[String].length > 100, clue)
        }
      })
    }
  }
}
