package it.evadid.workbook.sync.destination


import it.evadid.core.datastructures.state.State
import it.evadid.core.util.logging.BasicLogger
import it.evadid.core.util.logging.derived.SyncLogger
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.sync.*
import it.evadid.workbook.sync.remote.{HistoryQuery, HistoryRequest}
import it.evadid.workbook.sync.model.{HistoryInformation, InteractionHistoryJson}
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.{AnswerChangedEvent, EventId}
import it.evadid.workbook.sync.destination.BufferedSyncDestinationHandler.Flushing
import munit.FunSuite
import scala.concurrent.{ExecutionContext, Future, Promise}
import java.time.{LocalDateTime, ZoneOffset}
import java.util.UUID

class BufferedSyncDestinationHandlerSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val context = UsageContext("program", "workbook", "user")
  private val key = context.toSyncContext("answer")

  private def saved(value: String): InteractionHistoryJson = {
    val format = InteractionFormat.TextInteractionFormat
    val history = InteractionHistory.empty(format)
      .addEvent(AnswerChangedEvent[format.type](value, LocalDateTime.of(2026, 1, 1, 12, 0).toInstant(ZoneOffset.UTC), UpdateImportance.MAJOR, eventId(value)))
    InteractionHistoryJson.fromHistory(format, history)
  }

  private def eventId(value: String): EventId = EventId(new UUID(0L, value.hashCode.toLong).toString)

  private def merged(values: String*): InteractionHistoryJson = values.map(saved).reduce(_.merge(_))

  /** Lists `keys` through `handler`. */
  private def read(handler: SyncDestinationHistoryHandler, keys: SyncContext*): Future[HistoryInformation] =
    readWith(handler, EventSyncStrategy.SYNC_EVERYTHING, Map.empty, keys *)

  private def readWith(handler: SyncDestinationHistoryHandler, strategy: EventSyncStrategy, known: Map[SyncContext, Set[EventId]],
      keys: SyncContext*): Future[HistoryInformation] =
    handler.readHistoryInformation(HistoryRequest(Seq(HistoryQuery.AllKnown(keys.toSet)), known), strategy)

  /** Makes the destination's stores wait on the returned gate; the first promise completes once a store has started. */
  private def gateStores(destination: Destination): (Promise[Unit], Promise[SyncSuccess[EventId]]) = {
    val started = Promise[Unit]()
    val gate = Promise[SyncSuccess[EventId]]()
    destination.storeResult.set(() => {
      started.trySuccess(());
      gate.future
    })
    (started, gate)
  }

  /** One write and one read fail with `error`; after `recover`, a retried write reaches the destination. */
  private def assertBatchFailsThenRetries(destination: Destination, error: Throwable)(recover: => Unit): Future[Unit] = {
    val buffered = destination.toBuffered
    val writing = buffered.storeHistory(key, saved("first"))
    val reading = read(buffered, key)
    buffered.flush(true)
    for {
      writeError <- writing.failed
      readError <- reading.failed
      _ = assert(writeError eq error)
      _ = assert(readError eq error)
      _ = recover
      retried = buffered.storeHistory(key, saved("retry"))
      _ = buffered.flush(true)
      _ <- retried
    } yield assertEquals(destination.writes.now().last, Map(key -> saved("retry")))
  }

  private class Destination extends SyncDestinationHistoryHandler {
    val syncLogger = SyncLogger(BasicLogger())
    val definition = SyncDestinationDefinition.defaultBrowserHistory
    val writes = State(List.empty[Map[SyncContext, InteractionHistoryJson]])
    val reads = State(List.empty[(HistoryRequest[SyncContext], EventSyncStrategy)])
    val storeResult = State[() => Future[SyncSuccess[EventId]]](() => Future.successful(SyncSuccess.emptyNow()))
    /** Answers every key in full with an answer named after it. */
    val readResult = State[(HistoryRequest[SyncContext], EventSyncStrategy) => Future[HistoryInformation]]((request, _) =>
      Future.successful(HistoryInformation.empty.copy(full = request.keys.map(key => key -> saved(key.keyForSerialisation)).toMap)))
    val removals = State(List.empty[Map[SyncContext, Set[EventId]]])

    def storeHistories(values: Map[SyncContext, InteractionHistoryJson], removed: Map[SyncContext, Set[EventId]])(using ExecutionContext) = {
      writes.update(_ :+ values)
      removals.update(_ :+ removed)
      storeResult.now()()
    }

    def readHistoryInformation(request: HistoryRequest[SyncContext], strategy: EventSyncStrategy)(using ExecutionContext) = {
      reads.update(_ :+ (request -> strategy))
      readResult.now()(request, strategy)
    }

    def clearAllHistories(ctx: UsageContext)(using ExecutionContext) = clearValues(ctx)

    def clearValue(key: SyncContext)(implicit ec: ExecutionContext) = Future.successful(SyncSuccess.emptyNow[SyncContext]())

    def clearValues(ctx: UsageContext)(implicit ec: ExecutionContext) = Future.successful(SyncSuccess.emptyNow[SyncContext]())
  }

  test("one flush batches all keys, merges queued event histories and removals in order and completes every caller") {
    val destination = new Destination
    val buffered = destination.toBuffered
    val other = context.toSyncContext("other")
    val first = buffered.storeHistory(key, saved("old"))
    val second = buffered.storeHistories(Map(key -> saved("new"), other -> saved("other")), Map.empty)
    // A later removal drops what an earlier request sent; a later store keeps what an earlier one removed.
    val third = buffered.storeHistories(Map.empty, Map(key -> Set(eventId("new")), other -> Set(eventId("other"), eventId("gone"))))
    val fourth = buffered.storeHistories(Map(other -> saved("other")), Map.empty)
    assertEquals(destination.writes.now(), Nil)
    buffered.flush(true)
    Future.sequence(Seq(first, second, third, fourth)).map { _ =>
      assertEquals(destination.writes.now(), List(Map(key -> saved("old"), other -> saved("other"))))
      assertEquals(destination.removals.now(), List(Map(key -> Set(eventId("new")), other -> Set(eventId("gone")))))
    }
  }
  test("every caller of a merged batch receives the confirmations of its own events only") {
    val destination = new Destination
    val other = context.toSyncContext("other")
    destination.storeResult.set(() => Future.successful(SyncSuccess.emptyNow[EventId]().copy(
      elementsAdded = Set(eventId("old"), eventId("other")), elementsUnchanged = Set(eventId("new")))))
    val buffered = destination.toBuffered
    val first = buffered.storeHistory(key, saved("old"))
    val second = buffered.storeHistories(Map(key -> saved("new"), other -> saved("other")), Map.empty)
    val third = buffered.storeHistory(other, saved("unconfirmed"))
    buffered.flush(true)
    for {a <- first; b <- second; c <- third} yield {
      assertEquals(destination.writes.now().size, 1)
      assertEquals(a.elementsStored, Set(eventId("old")))
      assertEquals((b.elementsAdded, b.elementsUnchanged), (Set(eventId("other")), Set(eventId("new"))))
      assertEquals(c.elementsStored, Set.empty[EventId])
    }
  }
  test("queued reads share one request per strategy; each caller receives the answer for its own keys only") {
    val destination = new Destination
    val buffered = destination.toBuffered
    val (other, third) = (context.toSyncContext("other"), context.copy(userId = "other").toSyncContext("answer"))
    val first = readWith(buffered, EventSyncStrategy.SYNC_MAJOR, Map(key -> Set(eventId("a"))), key)
    val second = readWith(buffered, EventSyncStrategy.SYNC_MAJOR, Map(key -> Set(eventId("b"))), other, third)
    val failure = IllegalStateException("unreachable")
    destination.readResult.set((request, strategy) => if strategy == EventSyncStrategy.SYNC_LAST then Future.failed(failure)
    else Future.successful(HistoryInformation.empty.copy(full = request.keys.map(key => key -> saved(key.keyForSerialisation)).toMap)))
    val failing = readWith(buffered, EventSyncStrategy.SYNC_LAST, Map.empty, key)
    buffered.flush(true)
    for {
      a <- first
      b <- second
      error <- failing.failed
    } yield {
      assertEquals(a.full, Map(key -> saved("answer")))
      assertEquals(b.full.keySet, Set(other, third))
      assert(error eq failure, "a failing read fails only the callers of its strategy")
      val (shared, strategy) = destination.reads.now().find(_._2 == EventSyncStrategy.SYNC_MAJOR).get
      assertEquals((shared.keys, strategy), (Set(key, other, third), EventSyncStrategy.SYNC_MAJOR))
      assertEquals(shared.latestFullyKnown, Map(key -> Set(eventId("a"), eventId("b"))))
      assertEquals(destination.reads.now().size, 2)
    }
  }
  test("flushed write batches stay ordered and a failed batch does not block retries") {
    val destination = new Destination
    val buffered = destination.toBuffered
    val (started, gate) = gateStores(destination)
    val first = buffered.storeHistory(key, saved("first"))
    buffered.flush(true)
    started.future.flatMap { _ =>
      destination.storeResult.set(() => Future.successful(SyncSuccess.emptyNow()))
      val second = buffered.storeHistory(key, saved("second"))
      buffered.flush(true)
      assertEquals(destination.writes.now(), List(Map(key -> saved("first"))))
      gate.failure(IllegalStateException("first failed"))
      first.failed.flatMap(_ => second).map(_ => assertEquals(destination.writes.now(), List(Map(key -> saved("first")), Map(key -> saved("second")))))
    }
  }
  test("the reader/writer adapter registers bulk requests before flushing") {
    val destination = new Destination
    val bound = SyncInformation(destination.definition).forContext(context, _ => destination.toBuffered)
    val format = InteractionFormat.TextInteractionFormat
    val typed = FormattedSyncDestination(bound, format)

    def history(value: String) = saved(value).typedAs(format)

    val writing = typed.writer.writeAll(bound.handler.syncLogger, Map(key -> history("one"), context.toSyncContext("other") -> history("two")), Map.empty)
    typed.writer.flush(bound.handler.syncLogger, true)
    writing.map(_ => assertEquals(destination.writes.now().head.size, 2))
  }
  test("the request count threshold flushes automatically without an explicit flush") {
    val destination = new Destination
    val buffered = destination.toBuffered
    val pending = (1 to 30).map(index => buffered.storeHistory(key, saved(index.toString)))
    Future.sequence(pending).map { _ =>
      assertEquals(destination.writes.now(), List(Map(key -> (1 to 30).map(index => saved(index.toString)).reduce(_.merge(_)))))
      assertEquals(buffered.timestamps, Set.empty)
    }
  }

  test("a buffer that flushes after the task sends what the task queued as one write and one read, without a forced flush") {
    val destination = new Destination
    val scheduled = State(List.empty[() => Unit])
    val buffered = BufferedSyncDestinationHandler(destination, Flushing.AfterTask(run => scheduled.update(_ :+ run)))
    val pending = (1 to 3).map(index => buffered.storeHistory(key, saved(index.toString)))
    val reading = read(buffered, key)
    assertEquals((scheduled.now().size, destination.writes.now()), (1, Nil), "one flush is scheduled; nothing is sent before it")
    scheduled.now().foreach(_())
    Future.sequence(pending).zip(reading).map { _ =>
      assertEquals(destination.writes.now(), List(Map(key -> merged("1", "2", "3"))))
      assertEquals(destination.reads.now().size, 1)
    }
  }

  test("reads in a batch wait for its writes and observe the committed values") {
    val committed = State(Map.empty[SyncContext, InteractionHistoryJson])
    val destination = new Destination {
      override def storeHistories(values: Map[SyncContext, InteractionHistoryJson], removed: Map[SyncContext, Set[EventId]])(using ExecutionContext) =
        super.storeHistories(values, removed).map { success => committed.update(_ ++ values); success }

      override def readHistoryInformation(request: HistoryRequest[SyncContext], strategy: EventSyncStrategy)(using ExecutionContext) = {
        reads.update(_ :+ (request -> strategy))
        Future.successful(HistoryInformation.empty.copy(full = committed.now()))
      }
    }
    val (started, gate) = gateStores(destination)
    val buffered = destination.toBuffered
    val writing = buffered.storeHistory(key, saved("saved"))
    val reading = read(buffered, key)
    buffered.flush(true)
    started.future.flatMap { _ =>
      assertEquals(destination.reads.now(), Nil)
      assert(!reading.isCompleted)
      gate.success(SyncSuccess.emptyNow())
      writing.flatMap(_ => reading).map(result => assertEquals(result.full(key), saved("saved")))
    }
  }

  test("synchronous handler exceptions fail their callers and do not block the next batch") {
    val destination = new Destination
    val error = IllegalStateException("synchronous failure")
    destination.storeResult.set(() => throw error)
    destination.readResult.set((_, _) => throw error)
    assertBatchFailsThenRetries(destination, error)(destination.storeResult.set(() => Future.successful(SyncSuccess.emptyNow())))
  }

  test("a clear runs after pending writes and before writes submitted afterwards") {
    val operations = State(List.empty[String])
    val persisted = State(Map.empty[SyncContext, InteractionHistoryJson])
    val destination = new Destination {
      override def storeHistories(values: Map[SyncContext, InteractionHistoryJson], removed: Map[SyncContext, Set[EventId]])(using ExecutionContext) = {
        operations.update(_ :+ s"write:${values(key)}")
        super.storeHistories(values, removed).map { success => persisted.update(_ ++ values); success }
      }

      override def clearValues(ctx: UsageContext)(implicit ec: ExecutionContext) = {
        operations.update(_ :+ "clear")
        persisted.set(Map.empty)
        Future.successful(SyncSuccess.emptyNow[SyncContext]())
      }
    }
    val (started, gate) = gateStores(destination)
    val buffered = destination.toBuffered
    val old = buffered.storeHistory(key, saved("old"))
    buffered.flush(true)
    started.future.flatMap { _ =>
      val clearing = buffered.clearValues(context)
      destination.storeResult.set(() => Future.successful(SyncSuccess.emptyNow()))
      val fresh = buffered.storeHistory(key, saved("new"))
      buffered.flush(true)
      assertEquals(operations.now(), List(s"write:${saved("old")}"))
      gate.success(SyncSuccess.emptyNow())
      for {_ <- old; _ <- clearing; _ <- fresh} yield {
        assertEquals(operations.now(), List(s"write:${saved("old")}", "clear", s"write:${saved("new")}"))
        assertEquals(persisted.now(), Map(key -> saved("new")))
      }
    }
  }

  test("a delegated buffer is flushed after requests have actually been registered") {
    val destination = new Destination
    val inner = destination.toBuffered
    val buffered = BufferedSyncDestinationHandler(inner)
    val writing = buffered.storeHistory(key, saved("saved"))
    val reading = read(buffered, key)
    buffered.flush(true)
    writing.flatMap(_ => reading).map { response =>
      assertEquals(destination.writes.now(), List(Map(key -> saved("saved"))))
      assertEquals(response.full.keySet, Set(key))
      assertEquals(inner.timestamps, Set.empty)
    }
  }

  test("a delegate flush failure reaches waiting callers and the next batch can retry") {
    val failing = State(true)
    val error = IllegalStateException("flush failed")
    val destination = new Destination {
      override def flush(forceFlush: Boolean): Unit = if failing.now() then throw error
    }
    assertBatchFailsThenRetries(destination, error)(failing.set(false))
  }
  test("a malformed history is rejected on submission without failing the other queued writes") {
    val destination = new Destination
    val buffered = destination.toBuffered
    val valid = buffered.storeHistory(key, saved("valid"))
    val invalid = buffered.storeHistory(context.toSyncContext("invalid"), InteractionHistoryJson(InteractionFormat.TextInteractionFormat, "{\"not\": \"a history\"}"))
    assert(invalid.isCompleted, "the request never joins the batch")
    buffered.flush(true)
    for {
      _ <- invalid.failed
      _ <- valid
    } yield assertEquals(destination.writes.now(), List(Map(key -> saved("valid"))))
  }

  test("queued histories of a key whose events conflict are left out and reported; the other keys are stored") {
    val destination = new Destination
    val buffered = destination.toBuffered
    val format = InteractionFormat.TextInteractionFormat
    val conflicting = InteractionHistoryJson.fromHistory(format, InteractionHistory.empty(format).addEvent(AnswerChangedEvent[format.type](
      "changed", LocalDateTime.of(2026, 1, 1, 12, 0).toInstant(ZoneOffset.UTC), UpdateImportance.MAJOR, eventId("first"))))
    val other = context.toSyncContext("other")
    val first = buffered.storeHistory(key, saved("first"))
    val second = buffered.storeHistories(Map(key -> conflicting, other -> saved("other")), Map.empty)
    buffered.flush(true)
    for {
      firstStored <- first
      secondStored <- second
    } yield {
      assertEquals(destination.writes.now(), List(Map(other -> saved("other"))))
      assertEquals(firstStored.elementsStored, Set.empty[EventId], "the conflicting events stay unconfirmed")
      val out = destination.syncLogger.getOut()
      assert(out.contains("Recovered from exception by: Left out the conflicting histories of answer from a batched store"), out)
    }
  }
}
