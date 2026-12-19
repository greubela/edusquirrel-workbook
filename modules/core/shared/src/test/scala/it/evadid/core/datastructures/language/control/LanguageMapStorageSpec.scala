package it.evadid.core.datastructures.language.control

import it.evadid.core.datastructures.language.{LanguageMapContent, LanguageMapContentId, LanguageScope, LanguageSelection}
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.serialization.abstractions.{LanguageMapEntry, ParsedTriples}
import it.evadid.core.datastructures.language.serialization.LanguageMapInputSource
import it.evadid.core.util.logging.{BasicLogger, Logger}
import scala.concurrent.Future
import munit.FunSuite
import upickle.default.*

class LanguageMapStorageSpec extends FunSuite {
  private val id = LanguageMapContentId("test", "message")

  test("storage reports triple counts and numeric language coverage without dumping translations") {
    def text(contentId: LanguageMapContentId, language: HumanLanguage, value: String) =
      LanguageMapEntry(contentId, LanguageScope.Only(language), LanguageMapContent.plain(value))

    val entries = Set(text(id, English, "private English text"), text(id, German, "private German text"),
      text(LanguageMapContentId("test", "other"), English, "private other text"))
    val logger = BasicLogger()
    val storage = LanguageMapStorage.empty.withLoadedTriples(logger, Set.empty, ParsedTriples(entries))
    assertEquals(storage.parsedTriples.size, 3)
    assertEquals(storage.languageMaps.size, 2)
    assert(logger.getOut().contains("from 0 to 3 triples"))
    assert(logger.getOut().contains("fewest entries (1)"))
    assert(logger.getOut().contains("most entries (2)"))
    assert(!logger.getOut().contains("private"))
    val restored = read[LanguageMapStorage](write(storage))
    assertEquals(restored.parsedTriples, storage.parsedTriples)
    assertEquals(restored.languageMaps(id).resolveText(LanguageSelection(German, Python)), "private German text")
  }

  test("loading triples that change no entry keeps the triples and their maps") {
    val entries = Set(LanguageMapEntry(id, LanguageScope.Only(English), LanguageMapContent.plain("text")))
    val storage = LanguageMapStorage.empty.withLoadedTriples(BasicLogger(), Set.empty, ParsedTriples(entries))
    val reloaded = storage.withLoadedTriples(BasicLogger(), Set.empty, ParsedTriples(entries))
    assert(reloaded.parsedTriples eq storage.parsedTriples)
    assert(reloaded.languageMaps eq storage.languageMaps)
  }

  test("merging loaded triples tracks all sources without triggering IO or persisting runtime sources") {
    def source = new LanguageMapInputSource {
      def loadAllTriples(logger: Logger): Future[ParsedTriples] = throw AssertionError("Unexpected IO")
    }

    val previous = source
    val additional = source
    val storage = LanguageMapStorage(ParsedTriples.empty, Set(previous))
      .withLoadedTriples(BasicLogger(), Set(additional), ParsedTriples.empty)
    assertEquals(storage.loadedSources, Set(previous, additional))
    assertEquals(read[LanguageMapStorage](write(storage)).loadedSources, Set.empty[LanguageMapInputSource])
  }

  test("text and code under one ID are reported") {
    val logger = BasicLogger()
    val code = LanguageMapEntry(id, LanguageScope.AllLanguages, LanguageMapContent.Code(Java, "x"))
    val text = LanguageMapEntry(id, LanguageScope.Only(English), LanguageMapContent.plain("x"))
    LanguageMapStorage.empty.withLoadedTriples(logger, Set.empty, ParsedTriples(Set(code, text)))
    assert(logger.getOut().contains("mixing text and code entries: test/message"))
  }
}
