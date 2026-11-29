package it.evadid.core.datastructures.storage


import it.evadid.core.datastructures.state.State
import it.evadid.core.datastructures.state.async.AsyncDataState.*
import it.evadid.core.datastructures.state.async.AsyncDataState
import it.evadid.core.datastructures.storage.AsyncDataCache.*
import it.evadid.util.logging.Logger
import it.evadid.util.logging.derived.PrintToStdLogger
import munit.FunSuite

import java.time.Instant
import scala.collection.mutable.ListBuffer
import scala.concurrent.{ExecutionContext, Future, Promise}

class AsyncDataCacheSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global
  private val logger = Logger.withNameAndPrefixes(printMap = PrintToStdLogger.printNothing)

  private class Cache(retry: Boolean = true, capacity: Option[Int] = None) extends AsyncDataCache[String, String](logger, retry, capacity) {
    val requests = ListBuffer.empty[(String, Promise[String])]
    override protected def executeLoading(input: String)(ec: ExecutionContext): Future[String] = {
      val pending = Promise[String]()
      requests += input -> pending
      pending.future
    }
    override protected def formatInputForLogging(input: String): String = input
    override protected def formatOutputForLogging(output: String): String = output
  }

  test("registered futures share cache waiters without invoking the loader") {
    val cache = new Cache()
    val supplied = Promise[String]()
    val ignored = Promise[String]()
    cache.informAboutExistingFuture("a", supplied.future)
    val waiting = cache.loadAsFuture("a")
    cache.informAboutExistingFuture("a", ignored.future)
    ignored.success("ignored")
    supplied.success("registered")
    waiting.flatMap { value =>
      assertEquals(value, "registered")
      assertEquals(cache.requests.size, 0)
      cache.informAboutExistingFuture("a", Future.successful("also ignored"))
      cache.loadAsFuture("a").map(result => assertEquals(result, "registered"))
    }
  }

  test("replacement registered futures retain the observable and reject stale completion") {
    val cache = new Cache()
    val observable = cache.loadIntoVariable("a")
    val original = cache.loadAsFuture("a")
    val replacement = Promise[String]()
    cache.informAboutExistingFuture("a", replacement.future, replaceIfExist = true)
    val current = cache.loadAsFuture("a")
    replacement.success("current")
    current.flatMap { _ =>
      cache.requests.head._2.success("stale")
      original.map { oldResult =>
        assertEquals(oldResult, "stale")
        assertEquals(cache.cacheCopy(), Map("a" -> "current"))
        assertEquals(observable.stateNow().value, Some("current"))
      }
    }
  }

  test("registered futures replace failed and deleted entries without forcing replacement") {
    val cache = new Cache(retry = false)
    val failed = cache.loadAsFuture("a")
    cache.requests.head._2.failure(new IllegalStateException("failed"))
    failed.failed.flatMap { _ =>
      cache.informAboutExistingFuture("a", Future.successful("recovered"))
      cache.loadAsFuture("a").flatMap { recovered =>
        assertEquals(recovered, "recovered")
        cache.removeFromCache(List("a"))
        cache.informAboutExistingFuture("a", Future.successful("replaced deleted"))
        cache.loadAsFuture("a").map(value => assertEquals(value, "replaced deleted"))
      }
    }
  }

  test("request registration precedes synchronous loader reentry") {
    val pending = Promise[String]()
    val reentered = Promise[Future[String]]()
    val cache = new AsyncDataCache[String, String](logger) {
      def formatInputForLogging(input: String): String = input
      def formatOutputForLogging(output: String): String = output
      def executeLoading(input: String)(ec: ExecutionContext): Future[String] = {
        assertEquals(getCurrentElementStatus(input), CacheElementStatus.STARTED())
        reentered.success(loadAsFuture(input))
        pending.future
      }
    }
    val first = cache.loadAsFuture("a")
    pending.success("loaded")
    reentered.future.flatMap(second => first.zip(second)).map(values => assertEquals(values, ("loaded", "loaded")))
  }

  test("synchronous loader errors fail the returned future and can be replaced") {
    val error = new IllegalStateException("loader threw")
    val cache = new AsyncDataCache[String, String](logger, retryFailedOnNextFetch = false) {
      def formatInputForLogging(input: String): String = input
      def formatOutputForLogging(output: String): String = output
      def executeLoading(input: String)(ec: ExecutionContext): Future[String] = throw error
    }
    cache.loadAsFuture("a").failed.flatMap { failure =>
      assert(failure eq error)
      cache.informAboutExistingFuture("a", Future.successful("replacement"))
      cache.loadAsFuture("a").map(value => assertEquals(value, "replacement"))
    }
  }

  test("concurrent requests share one load and successful results are reused") {
    val cache = new Cache()
    val first = cache.loadAsFuture("a")
    val second = cache.loadAsFuture("a")
    assertEquals(cache.requests.size, 1)
    assertEquals(cache.cacheCopy(), Map.empty[String, String])
    cache.requests.head._2.success("loaded")
    first.zip(second).flatMap { values =>
      assertEquals(values, ("loaded", "loaded"))
      assertEquals(cache.getSyncIfInCache("a", false), Some("loaded"))
      assertEquals(cache.cacheCopy(), Map("a" -> "loaded"))
      cache.loadAsFuture("a").map { value =>
        assertEquals(value, "loaded")
        assertEquals(cache.requests.size, 1)
      }
    }
  }

  test("force reload replaces a successful request and updates its existing observable") {
    val cache = new Cache()
    val observable = cache.loadIntoVariable("a")
    val oldPublished = Promise[Unit]()
    val newPublished = Promise[Unit]()
    observable.observeAllStates.addObserver(state => {
      if (state.value.contains("old")) oldPublished.trySuccess(())
      if (state.value.contains("new")) newPublished.trySuccess(())
    })
    assert(observable.stateNow().isLoading)
    val first = cache.loadAsFuture("a")
    cache.requests.head._2.success("old")
    first.zip(oldPublished.future).flatMap { _ =>
      assertEquals(observable.stateNow().value, Some("old"))
      val next = cache.loadAsFuture("a", forceReloading = true)
      assertEquals(cache.requests.size, 2)
      cache.requests.last._2.success("new")
      next.zip(newPublished.future).map { (value, _) =>
        assertEquals(value, "new")
        assertEquals(observable.stateNow().value, Some("new"))
      }
    }
  }

  test("failed requests retain the cause when automatic retries are disabled") {
    val cache = new Cache(retry = false)
    val failure = new IllegalStateException("offline")
    val first = cache.loadAsFuture("a")
    cache.requests.head._2.failure(failure)
    first.failed.flatMap { error =>
      assert(error eq failure)
      assertEquals(cache.cacheCopy(), Map.empty[String, String])
      cache.loadAsFuture("a").failed.map { nextError =>
        assert(nextError eq failure)
        assertEquals(cache.requests.size, 1)
      }
    }
  }

  test("failed requests retry on the next fetch and recover") {
    val cache = new Cache()
    val first = cache.loadAsFuture("a")
    cache.requests.head._2.failure(new IllegalStateException("offline"))
    first.failed.flatMap { _ =>
      val retry = cache.loadAsFuture("a")
      assertEquals(cache.requests.size, 2)
      cache.requests.last._2.success("recovered")
      retry.map(value => assertEquals(value, "recovered"))
    }
  }

  test("deleting a result removes it from snapshots and the next request reloads it") {
    val cache = new Cache()
    val first = cache.loadAsFuture("a")
    cache.requests.head._2.success("old")
    first.flatMap { _ =>
      cache.removeFromCache(List("a", "unknown"))
      assertEquals(cache.cacheCopy(), Map.empty[String, String])
      assertEquals(cache.getSyncIfInCache("a", false), None)
      val next = cache.loadAsFuture("a")
      assertEquals(cache.requests.size, 2)
      cache.requests.last._2.success("new")
      next.map(value => assertEquals(value, "new"))
    }
  }

  test("reloading a deleted entry starts the loader once and preserves its observable") {
    val cache = new Cache()
    val observable = cache.loadIntoVariable("a")
    val first = cache.loadAsFuture("a")
    cache.requests.head._2.success("old")
    first.flatMap { _ =>
      cache.removeFromCache(List("a"))
      val next = cache.loadIntoVariable("a", forceReloading = true)
      val completed = cache.loadAsFuture("a")
      assertEquals(cache.requests.size, 2, "Reading the previous observable must not start an extra load")
      cache.requests.last._2.success("new")
      completed.map { result =>
        assertEquals(result, "new")
        assertEquals(observable.stateNow().value, Some("new"))
        assertEquals(next.stateNow().value, Some("new"))
      }
    }
  }

  test("batch requests preserve successes and failures independently") {
    val cache = new Cache(retry = false)
    val error = new IllegalArgumentException("bad input")
    val batch = cache.loadAllAsFuture(List("good", "bad"))
    cache.requests.find(_._1 == "good").get._2.success("result")
    cache.requests.find(_._1 == "bad").get._2.failure(error)
    batch.map { result =>
      assertEquals(result("good"), Right("result"))
      assertEquals(result("bad"), Left(error))
    }
  }

  test("a waiter attached after completion immediately receives the cached request outcome") {
    val cache = new Cache()
    val state = State[AsyncDataState[Nothing, String]](AsyncDataLoading())
    val request = StartedRequest(cache, "a", state)
    request.succeeded("already finished")
    val late = request.createFuture
    assert(late.isCompleted, "Completion must not be lost before the first waiter is attached")
    late.map(result => assertEquals(result, "already finished"))
  }

  test("a waiter attached after failure immediately receives the original cause") {
    val cache = new Cache()
    val request = StartedRequest(cache, "a", State[AsyncDataState[Nothing, String]](AsyncDataLoading()))
    val failure = IllegalStateException("already failed")
    request.failed("a", failure)
    val late = request.createFuture
    assert(late.isCompleted, "A completed failure must not leave subsequent waiters pending")
    late.failed.map(error => assert(error eq failure))
  }

  test("invalidated in-flight results resolve their waiters without reappearing in the cache") {
    val cache = new Cache()
    assertEquals(cache.statusSnapshot, Map.empty)
    val pending = cache.loadAsFuture("a")
    assertEquals(cache.statusSnapshot.get("a"), Some(CacheElementStatus.STARTED()))
    cache.removeFromCache(List("a"))
    cache.requests.head._2.success("obsolete")
    pending.map { result =>
      assertEquals(result, "obsolete")
      assertEquals(cache.getSyncIfInCache("a", false), None)
      assertEquals(cache.statusSnapshot.get("a"), Some(CacheElementStatus.DELETED()))
    }
  }

  test("an older load cannot overwrite the completed replacement") {
    val cache = new Cache()
    val old = cache.loadAsFuture("a")
    val replacement = cache.loadAsFuture("a", forceReloading = true)
    cache.requests.last._2.success("current")
    replacement.flatMap { _ =>
      cache.requests.head._2.success("old")
      old.map { result =>
        assertEquals(result, "old")
        assertEquals(cache.getSyncIfInCache("a", false), Some("current"))
      }
    }
  }

  test("age-based loads reuse a result at its timestamp and reload older results") {
    val cache = new Cache()
    val before = Instant.now().minusSeconds(1)
    val first = cache.loadAsFuture("a")
    cache.requests.head._2.success("old")
    first.flatMap { _ =>
      cache.loadAsFuture("a", before).flatMap { reused =>
        assertEquals(reused, "old")
        assertEquals(cache.requests.size, 1)
        val next = cache.loadAsFuture("a", Instant.now().plus(java.time.Duration.ofDays(1)))
        assertEquals(cache.requests.size, 2)
        cache.requests.last._2.success("new")
        next.map(value => assertEquals(value, "new"))
      }
    }
  }

  test("empty batch loads do not invoke the loader") {
    val cache = new Cache()
    cache.loadAllAsFuture(List.empty[String], Instant.now()).map { result =>
      assertEquals(result, Map.empty[String, Either[Throwable, String]])
      assertEquals(cache.requests.size, 0)
    }
  }

  test("a capacity evicts the oldest finished entries but keeps loading ones") {
    val cache = new Cache(capacity = Some(2))
    val loads = Seq("a", "b", "c").map(cache.loadAsFuture(_))
    assertEquals(cache.statusSnapshot.keySet, Set("a", "b", "c"), "entries still loading are never evicted")
    cache.requests.foreach((input, pending) => pending.success(input.toUpperCase))
    Future.sequence(loads).flatMap { _ =>
      cache.loadAsFuture("d")
      assertEquals(cache.statusSnapshot.keySet, Set("c", "d"), "the oldest finished entries make room")
      val reloaded = cache.loadAsFuture("a")
      assertEquals(cache.requests.count(_._1 == "a"), 2, "an evicted input loads again")
      cache.requests.last._2.success("A again")
      reloaded.map(value => assertEquals(value, "A again"))
    }
  }

  test("a result known without loading is cached at once and completes a running load") {
    val cache = new Cache(capacity = Some(1))
    cache.informAboutResult("a", "known")
    assertEquals(cache.getSyncIfInCache("a", loadIfNotPresent = false), Some("known"))
    assertEquals(cache.requests.size, 0)
    val running = cache.loadAsFuture("b")
    cache.informAboutResult("b", "computed")
    running.map { value =>
      assertEquals(value, "computed")
      assertEquals(cache.cacheCopy(), Map("b" -> "computed"))
    }
  }
}
