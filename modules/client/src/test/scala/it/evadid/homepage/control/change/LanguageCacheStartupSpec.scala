package it.evadid.homepage.control.change

import it.evadid.core.datastructures.language.{AppLanguage, LanguageMapContent, LanguageMapContentId, LanguageScope}
import it.evadid.core.datastructures.language.serialization.abstractions.{LanguageMapEntry, ParsedTriples}
import munit.FunSuite

import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.util.Success

class LanguageCacheStartupSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val empty = ParsedTriples.empty
  private val cached = ParsedTriples(Set(LanguageMapEntry(LanguageMapContentId("basic/hello"), LanguageScope.Only(AppLanguage.English), LanguageScope.AllLanguages, LanguageMapContent.plain("Hello"))))

  private class Harness {
    val local = Promise[ParsedTriples]()
    val remote = Promise[Unit]()
    var installed = List.empty[ParsedTriples]
    var errors = List.empty[Throwable]
    var scheduled = List.empty[() => Unit]
    var refreshCalls = 0

    def start() = LanguageCacheStartup.run(
      () => local.future, triples => installed = installed :+ triples,
      () => {
        refreshCalls += 1;
        remote.future
      },
      work => scheduled = scheduled :+ work,
      error => errors = errors :+ error)
  }

  test("a cache hit is installed at once and the refresh runs as scheduled work; a failed refresh is reported and ends the startup's future") {
    val h = new Harness
    val refreshed = h.start()
    h.local.success(cached)
    Future.unit.flatMap { _ =>
      assertEquals(h.installed, List(cached))
      assertEquals(h.refreshCalls, 0)
      assertEquals(h.scheduled.size, 1)
      h.scheduled.head()
      h.remote.failure(new IllegalStateException("offline"))
      refreshed.transform { result =>
        assertEquals(h.refreshCalls, 1)
        assertEquals(result.failed.toOption.map(_.getMessage), Some("offline"))
        assertEquals(h.errors.map(_.getMessage), List("offline"))
        Success(())
      }
    }
  }

  test("without a cached map the refresh starts at once and the future waits for it") {
    val h = new Harness
    val ready = h.start()
    h.local.success(empty)
    Future.unit.flatMap { _ =>
      assert(ready.value.isEmpty)
      assertEquals(h.refreshCalls, 1)
      assertEquals(h.installed, Nil)
      h.remote.success(())
      ready
    }
  }

  test("corrupt cache falls back to remote without installing anything") {
    val h = new Harness
    val ready = h.start()
    h.local.failure(new IllegalArgumentException("corrupt"))
    Future.unit.flatMap { _ =>
      assert(ready.value.isEmpty)
      assertEquals(h.errors.map(_.getMessage), List("corrupt"))
      assertEquals(h.installed, Nil)
      h.remote.success(())
      ready
    }
  }

  test("a synchronously unavailable IndexedDB falls back to remote") {
    var installed = false
    val ready = LanguageCacheStartup.run(
      () => throw new IllegalStateException("IndexedDB unavailable"),
      _ => installed = true, () => Future.unit, work => work(), _ => ())
    ready.map(_ => assert(!installed))
  }

  test("a cold-start remote failure fails readiness rather than hanging") {
    val ready = LanguageCacheStartup.run(
      () => Future.successful(empty), _ => (),
      () => Future.failed(new IllegalStateException("offline")), work => work(), _ => ())
    ready.transform { result =>
      assertEquals(result.failed.get.getMessage, "offline")
      Success(())
    }
  }
}
