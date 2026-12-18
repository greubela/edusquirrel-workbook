package it.evadid.core.datastructures.language.control

import it.evadid.core.util.logging.derived.ConsoleLogger
import it.evadid.core.datastructures.language.*
import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage, Java, ProgrammingLanguage, Python}
import it.evadid.core.datastructures.state.State
import it.evadid.core.datastructures.state.observable.ConstantValueObservable
import munit.FunSuite
import scala.concurrent.{ExecutionContext, Future, Promise}

class LanguageMapIdResolverSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val first = LanguageMapContentId("test/first")
  private val second = LanguageMapContentId("test/second")
  private val translations = LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(English -> "hello", German -> "hallo")).forEverySecond[ProgrammingLanguage]

  test("resolution follows the current language across calls") {
    val language = State[HumanLanguage](German)
    val resolver = new LanguageMapIdResolver(language.observable.deriveValue(LanguageSelection(_, Python)), ConsoleLogger("resolver")) {
      def resolveMap(id: LanguageMapContentId): Future[LanguageMap[HumanAndProgrammingLanguage]] = Future.successful(translations)
    }
    resolver.resolveToString(first).flatMap { text =>
      assertEquals(text, "hallo")
      language.set(English)
      resolver.resolveToString(first).map(text => assertEquals(text, "hello"))
    }
  }

  test("missing selected-language translations fall back to English") {
    val resolver = new LanguageMapIdResolver(ConstantValueObservable(LanguageSelection(German, Python)), ConsoleLogger("resolver")) {
      def resolveMap(id: LanguageMapContentId): Future[LanguageMap[HumanAndProgrammingLanguage]] =
        Future.successful(LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(English -> "fallback")).forEverySecond[ProgrammingLanguage])
    }
    resolver.resolveToString(first).map(text => assertEquals(text, "fallback"))
  }

  test("single resolution preserves source failures") {
    val error = new IllegalArgumentException("missing map")
    val resolver = new LanguageMapIdResolver(ConstantValueObservable(LanguageSelection(English, Python)), ConsoleLogger("resolver")) {
      def resolveMap(id: LanguageMapContentId): Future[LanguageMap[HumanAndProgrammingLanguage]] = Future.failed(error)
    }
    resolver.resolveToString(first).failed.map(actual => assertEquals(actual, error))
  }

  test("batch resolution omits failed entries and returns successful ones") {
    val resolver = new LanguageMapIdResolver(ConstantValueObservable(LanguageSelection(English, Python)), ConsoleLogger("resolver")) {
      def resolveMap(id: LanguageMapContentId): Future[LanguageMap[HumanAndProgrammingLanguage]] =
        if (id == second) Future.failed(new IllegalArgumentException("unavailable")) else Future.successful(translations)
    }
    resolver.resolveAll(Seq(first, second)).map { (resolved, language) =>
      assertEquals(resolved, Map(first -> "hello"))
      assertEquals(language, English)
    }
  }

  test("batch resolution also isolates providers that throw before returning a Future") {
    val resolver = new LanguageMapIdResolver(ConstantValueObservable(LanguageSelection(English, Python)), ConsoleLogger("resolver")) {
      def resolveMap(id: LanguageMapContentId): Future[LanguageMap[HumanAndProgrammingLanguage]] =
        if id == second then throw IllegalStateException("synchronous lookup failure") else Future.successful(translations)
    }
    resolver.resolveToStrings(Seq(first, second)).map { result =>
      assertEquals(result, Map(first -> "hello"))
    }
  }

  test("empty batches succeed with the current language") {
    val resolver = new LanguageMapIdResolver(ConstantValueObservable(LanguageSelection(German, Python)), ConsoleLogger("resolver")) {
      def resolveMap(id: LanguageMapContentId): Future[LanguageMap[HumanAndProgrammingLanguage]] = throw new AssertionError("unexpected lookup")
    }
    resolver.resolveAll(Nil).map { (resolved, language) =>
      assertEquals(resolved, Map.empty[LanguageMapContentId, String])
      assertEquals(language, German)
    }
  }

  test("resolution waits for an asynchronously supplied map") {
    val pending = Promise[LanguageMap[HumanAndProgrammingLanguage]]()
    val resolver = new LanguageMapIdResolver(ConstantValueObservable(LanguageSelection(English, Python)), ConsoleLogger("resolver")) {
      def resolveMap(id: LanguageMapContentId): Future[LanguageMap[HumanAndProgrammingLanguage]] = pending.future
    }
    val text = resolver.resolveToString(first)
    assert(!text.isCompleted)
    pending.success(translations)
    text.map(actual => assertEquals(actual, "hello"))
  }

  test("code follows the selected programming language and translations project onto it") {
    val selection = State(LanguageSelection(German, Java))

    def code(human: LanguageScope[HumanLanguage], language: ProgrammingLanguage, text: String) =
      LanguageMap.Entry[HumanAndProgrammingLanguage](CombinedLanguage(human, LanguageScope.Only(language)), LanguageMapContent.Code(language, text))

    val map = LanguageMap[HumanAndProgrammingLanguage](Seq(
      code(LanguageScope.Only(German), Python, "# Hallo"), code(LanguageScope.AllLanguages, Java, "// hi")))
    val resolver = new LanguageMapIdResolver(selection.observable, ConsoleLogger("resolver")) {
      def resolveMap(id: LanguageMapContentId): Future[LanguageMap[HumanAndProgrammingLanguage]] = Future.successful(map)
    }
    for {
      java <- resolver.resolveToString(first)
      _ = selection.set(LanguageSelection(German, Python))
      python <- resolver.resolveToString(first)
      translations <- resolver.resolveTranslations(first)
    } yield {
      assertEquals(java, "// hi")
      assertEquals(python, "# Hallo")
      assertEquals(translations.contentIn(German).map(_.asString), Some("# Hallo"))
      assertEquals(translations.contentIn(English).map(_.asString), None)
    }
  }
}
