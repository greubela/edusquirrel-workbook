package it.evadid.core.datastructures.language.serialization

import it.evadid.core.util.logging.derived.ConsoleLogger
import it.evadid.core.datastructures.file.{CopyrightInfo, FileDescription, LoadedFile}
import it.evadid.core.datastructures.language.*
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.control.LanguageMapStorage
import it.evadid.core.datastructures.language.serialization.LanguageMapInputSource.*
import it.evadid.core.datastructures.language.serialization.abstractions.*
import it.evadid.core.util.error.SerializedException
import it.evadid.core.util.logging.{BasicLogger, Logger}
import munit.FunSuite
import scala.concurrent.{ExecutionContext, Future}
import upickle.default.*

class LanguageSerializationSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val id = LanguageMapContentId("lesson", "hello")

  private def text(language: LanguageScope[HumanLanguage], value: String, contentId: LanguageMapContentId = id) =
    LanguageMapEntry(contentId, language, LanguageScope.AllLanguages, LanguageMapContent.plain(value))

  private val regular = text(LanguageScope.Only(English), "Hello")
  private val universal = text(LanguageScope.AllLanguages, "fallback")
  private val empty = ParsedTriples.empty

  private def selection(language: HumanLanguage) = LanguageSelection(language, Python)

  private def file(name: String, content: String, failure: Option[Throwable] = None, synchronous: Boolean = false): FileDescription = new FileDescription {
    def copyrightInfo = CopyrightInfo.unknownCopyrightInfo

    def asUrlString = name

    def loadData(): Future[LoadedFile] = failure match {
      case Some(error) if synchronous => throw error
      case Some(error) => Future.failed(error)
      case None => Future.successful(LoadedFile(this, content.getBytes("UTF-8")))
    }

    def getChildrenFile(name: String, copyright: CopyrightInfo): Option[FileDescription] = Some(file(asUrlString + "/" + name, content))
  }

  private def info(description: FileDescription, language: LanguageScope[HumanLanguage]) =
    LanguageMapFileBasedSourceInfo(description, "lesson", language, summon[ExecutionContext])

  private def info(description: FileDescription, language: HumanLanguage): LanguageMapFileBasedSourceInfo =
    info(description, LanguageScope.Only(language))

  private def source(result: => Future[ParsedTriples]): LanguageMapInputSource = new LanguageMapInputSource {
    def loadAllTriples(logger: Logger) = result
  }

  test("JSON files decode UTF-8 translations with content identifiers") {
    val loader = LanguageMapSourceFileBased.forEvaFile(ConsoleLogger("LanguageSerializationSpec"), info(file("map.JSON", "{\"hello\":\"Grüße 🌳\"}"), German)).get
    loader.loadAllTriples(BasicLogger()).map { result =>
      assertEquals(result, ParsedTriples(Set(text(LanguageScope.Only(German), "Grüße 🌳"))))
    }
  }
  test("universal files produce language-independent entries") {
    LanguageMapSourceFileBased.forEvaFile(ConsoleLogger("LanguageSerializationSpec"), info(file("map.json", "{\"hello\":\"fallback\"}"), LanguageScope.AllLanguages)).get
      .loadAllTriples(BasicLogger()).map(result => assertEquals(result, ParsedTriples(Set(universal))))
  }
  test("structured values produce typed entries and malformed values are skipped") {
    val json = """{"md": {"markdown": "**a**"}, "code": {"code": {"Python": ["a", "b"], "Java": "c"}}, "bad": {"bold": "x"}}"""
    LanguageMapSourceFileBased.forEvaFile(ConsoleLogger("LanguageSerializationSpec"), info(file("map.json", json), English)).get.loadAllTriples(BasicLogger()).map { result =>
      assertEquals(result.entries.map(_.content), Set[LanguageMapContent](
        LanguageMapContent.Text("**a**", LanguageMapContent.TextFormat.Markdown),
        LanguageMapContent.Code(Python, "a\nb"), LanguageMapContent.Code(Java, "c")))
    }
  }
  test("empty files do not invoke their parser") {
    val loader = LanguageMapSourceFileBased(info(file("map.json", " \n"), English), (_, _) => fail("empty file was parsed"))
    loader.loadAllTriples(BasicLogger()).map(result => assertEquals(result, empty))
  }
  test("malformed JSON returns no triples") {
    LanguageMapSourceFileBased.forEvaFile(ConsoleLogger("LanguageSerializationSpec"), info(file("map.json", "{bad"), English)).get
      .loadAllTriples(BasicLogger()).map(result => assertEquals(result, empty))
  }
  test("failed file loads recover ordinary and serialized exceptions as no triples") {
    Future.traverse(List(new IllegalArgumentException("missing"), SerializedException("missing"))) { error =>
      LanguageMapSourceFileBased.forEvaFile(ConsoleLogger("LanguageSerializationSpec"), info(file("map.json", "", Some(error)), English)).get
        .loadAllTriples(BasicLogger()).map(result => assertEquals(result, empty))
    }
  }
  test("synchronous file loader exceptions are recovered through the returned future") {
    LanguageMapSourceFileBased.forEvaFile(ConsoleLogger("LanguageSerializationSpec"), info(file("map.json", "", Some(SerializedException("missing")), true), English)).get
      .loadAllTriples(BasicLogger()).map(result => assertEquals(result, empty))
  }
  test("synchronous fatal loader errors are not converted into missing translations") {
    val fatal = new LinkageError("fatal dependency error")
    val loader = LanguageMapSourceFileBased.forEvaFile(ConsoleLogger("LanguageSerializationSpec"), info(file("map.json", "", Some(fatal), synchronous = true), English)).get

    def thrownBy(action: => Any): Option[LinkageError] =
      try {
        action;
        None
      } catch {
        case error: LinkageError => Some(error)
      }

    assert(thrownBy(loader.loadAllTriples(BasicLogger())).contains(fatal))
    val failing = source(throw fatal)
    val collection = LanguageMapCollectionSource(Set(failing), summon[ExecutionContext])
    assert(thrownBy(collection.loadTriples(BasicLogger(), failing)).contains(fatal))
  }

  test("parser failures yield no triples") {
    val loader = LanguageMapSourceFileBased(info(file("map.json", "{}"), English),
      (_, _) => throw SerializedException("parser declined"))
    loader.loadAllTriples(BasicLogger()).map(result => assertEquals(result, empty))
  }

  test("successful file loads log counts instead of translation contents") {
    val logger = BasicLogger()
    val loader = LanguageMapSourceFileBased.forEvaFile(ConsoleLogger("LanguageSerializationSpec"), info(file("map.json", "{\"hello\":\"private translation text\"}"), English)).get
    loader.loadAllTriples(logger).map { result =>
      assertEquals(result.entries.head.content.asString, "private translation text")
      assert(!logger.getOut().contains("private translation text"))
    }
  }

  test("Snap translation files remap keys and recover malformed payloads") {
    val good = LanguageMapSourceFileBased.forSnapFile(info(file("map.js", "dictionary = {\n\"Hello\": \"Hi\"\n}"), English), _.toLowerCase).get
    val bad = LanguageMapSourceFileBased.forSnapFile(info(file("bad.js", "dictionary = {\nbad\n}"), English), identity).get
    good.loadAllTriples(BasicLogger()).flatMap { result =>
      assertEquals(result, ParsedTriples(Set(text(LanguageScope.Only(English), "Hi"))))
      bad.loadAllTriples(BasicLogger()).map(result => assertEquals(result, empty))
    }
  }
  test("Snap translation scripts are read as JavaScript: spread, comments, both quotes, escapes, later keys win") {
    val script = "SnapTranslator.dict.de = { ...SnapTranslator.dict.de,\n    \"move %n steps\": \"gehe %n Schritte\",\n" +
      "    \"pen\": \"Stift\",\n    // adjusted\n  /* TurtleStitch */\n  'About TurtleStitch...':\n    '\\u00dcber TurtleStitch!...',\n" +
      "  'Export to stitchcode.com\\'s service': 'http://x',\n  'pen': 'Nadel',\n};\n"
    val loader = LanguageMapSourceFileBased.forSnapFile(info(file("lang-de.js", script), English), identity).get
    loader.loadAllTriples(BasicLogger()).map { result =>
      assertEquals(result.entries.map(_.content.asString), Set("gehe %n Schritte", "Nadel", "\u00dcber TurtleStitch!...", "http://x"))
    }
  }

  test("directory factories request only declared language files") {
    assertEquals(LanguageMapSourceFileBased.forEvaFile(ConsoleLogger("LanguageSerializationSpec"), info(file("map.txt", ""), English)), None)
    val collection = forEvaLanguageMapFiles(ConsoleLogger("LanguageSerializationSpec"), Set(EvaDirectorySource("lesson", file("translations", "{}"), Set("en", "universal"))))
    assertEquals(collection.inputSources.size, 2)
    assertEquals(collection.inputSources.collect { case f: LanguageMapSourceFileBased => f.language },
      Set[LanguageScope[HumanLanguage]](LanguageScope.Only(English), LanguageScope.AllLanguages))
  }
  test("empty source collections avoid loading sources") {
    val collection = LanguageMapCollectionSource(Set.empty, summon[ExecutionContext])
    collection.loadTriples(BasicLogger(), source(fail("source loaded"))).flatMap { result =>
      assertEquals(result, empty)
      collection.loadAllTriples(BasicLogger()).map(result => assertEquals(result, empty))
    }
  }
  test("collections combine successful sources and recover asynchronous source errors") {
    val collection = LanguageMapCollectionSource(Set(
      source(Future.successful(ParsedTriples(Set(regular)))),
      source(Future.successful(ParsedTriples(Set(regular, universal)))),
      source(Future.failed(SerializedException("unavailable")))
    ), summon[ExecutionContext])
    collection.loadAllTriples(BasicLogger()).map(result => assertEquals(result, ParsedTriples(Set(regular, universal))))
  }
  test("collections isolate synchronous source errors without losing successful sources") {
    val collection = LanguageMapCollectionSource(Set(source(throw new IllegalStateException("offline")), source(Future.successful(ParsedTriples(Set(regular))))), summon[ExecutionContext])
    collection.loadAllTriples(BasicLogger()).map(result => assertEquals(result, ParsedTriples(Set(regular))))
  }
  test("parsed triples preserve text and code through their codec") {
    val code = LanguageMapEntry.code(id, LanguageScope.Only(German), LanguageMapContent.Code(Java, "\"Hi\"\n\\ 🌳"))
    val triples = ParsedTriples(Set(regular, universal, code))
    assertEquals(read[ParsedTriples](write(triples)), triples)
    assertEquals(triples.size, 3)
    assert(triples.toString.contains("3 entries"))
  }
  test("triples are saved grouped by content ID in the authored vocabulary") {
    assertEquals(ujson.read(write(ParsedTriples(Set(universal)))), ujson.read("""[["LangMapId(lesson/hello)",[["AllLanguages","AllLanguages","fallback"]]]]"""))
  }
  test("translation maps combine specific entries with language-independent fallbacks") {
    val onlyRegular = LanguageMapContentId("lesson", "regular")
    val onlyUniversal = LanguageMapContentId("lesson", "universal")
    val triples = ParsedTriples(Set(regular, text(LanguageScope.Only(English), "Hello", onlyRegular), universal,
      text(LanguageScope.AllLanguages, "fallback", onlyUniversal)))
    val maps = triples.languageMaps
    assertEquals(maps(id).resolveText(selection(English)), "Hello")
    assertEquals(maps(id).resolveText(selection(German)), "fallback")
    assertEquals(maps(onlyUniversal).resolveText(selection(German)), "fallback")
    assertEquals(maps(onlyRegular).withSecond(Python).contentIn(German).map(_.asString), None)
    assertEquals(empty.languageMaps, Map.empty)
  }
  test("text per programming language reaches its language's lookup and round-trips through the cache") {
    val snap = LanguageMapEntry(id, LanguageScope.Only(German), LanguageScope.Only(SnapLanguage), LanguageMapContent.plain("Fahne"))
    val triples = ParsedTriples(Set(text(LanguageScope.Only(German), "main"), snap))
    val map = triples.languageMaps(id)
    assertEquals(map.resolveText(LanguageSelection(German, SnapLanguage)), "Fahne")
    assertEquals(map.resolveText(LanguageSelection(German, Java)), "main")
    assertEquals(read[ParsedTriples](write(triples)), triples)
    intercept[SerializedException](LanguageMapEntry.authored(id, LanguageScope.AllLanguages, ujson.read("""{"byProgrammingLanguage": {"Snap": "x"}}""")))
  }
  test("refresh replaces cached content for the same key without losing other languages, keys or code variants") {
    val python = LanguageMapEntry.code(id, LanguageScope.Only(English), LanguageMapContent.Code(Python, "old"))
    val java = LanguageMapEntry.code(id, LanguageScope.Only(English), LanguageMapContent.Code(Java, "kept"))
    val old = ParsedTriples(Set(regular, text(LanguageScope.Only(German), "Hallo"), universal, python, java))
    val fresh = ParsedTriples(Set(text(LanguageScope.Only(English), "Updated"), python.copy(content = LanguageMapContent.Code(Python, "new"))))
    val replaced = old.withOverrides(fresh)
    assertEquals(replaced.size, 5)
    assertEquals(replaced.entries.map(_.content.asString), Set("Updated", "Hallo", "fallback", "new", "kept"))
    val store = LanguageMapStorage(old, Set.empty)
      .withLoadedTriples(BasicLogger(), Set.empty, fresh)
    assertEquals(store.languageMaps(id).withSecond(Python).getInLanguage(German), "Hallo")
    assertEquals(replaced.withOverrides(empty), replaced)
  }
  test("a large cache round-trips all text") {
    val entries = (0 until 3000).map(index => text(LanguageScope.Only(English), s"Text $index 🌳\n", LanguageMapContentId("large", index.toString))).toSet
    val triples = ParsedTriples(entries + universal)
    assertEquals(ParsedTriples.serializer.deserialize(ParsedTriples.serializer.serialize(triples)), triples)
  }

}
