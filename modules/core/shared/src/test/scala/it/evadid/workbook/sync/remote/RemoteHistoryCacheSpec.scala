package it.evadid.workbook.sync.remote

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.sync.Application
import it.evadid.workbook.session.user.UserId
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackRunningBehavior, InteractionFormat, ScaffolderReference}
import it.evadid.core.datastructures.state.State
import it.evadid.workbook.sync.remote.RemoteHistoryCache.EventSyncStatus
import it.evadid.core.util.logging.{BasicLogger, Logger}
import it.evadid.core.util.error.FailureCause
import it.evadid.core.util.logging.derived.{PrintToStdLogger, SyncLogger}
import it.evadid.workbook.sync.{EventSyncStrategy, SyncContext, SyncSuccess, UpdateImportance, UsageContext}
import it.evadid.workbook.history.events.*
import it.evadid.workbook.history.InteractionHistory
import java.time.{Instant, LocalDateTime, ZoneOffset}
import munit.FunSuite
import scala.concurrent.{ExecutionContext, Future, Promise}

import it.evadid.workbook.abstractions.InteractionFormat.TextInteractionFormat
import it.evadid.core.util.io.serializer.DefaultSerializer
import java.util.UUID

class RemoteHistoryCacheSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private type Event = InteractionEvent[TextInteractionFormat.type]
  private type History = InteractionHistory[TextInteractionFormat.type]

  private def metadataOf(event: Event): EventMetadata = InteractionHistory.empty(TextInteractionFormat).addEvent(event).metadata(event.eventId)

  private type Cache = RemoteHistoryCache[SyncContext, TextInteractionFormat.type, Destination]
  private val logger = SyncLogger(Logger.withNameAndPrefixes(printMap = PrintToStdLogger.printNothing))
  private val time = LocalDateTime.of(2026, 11, 16, 12, 0).toInstant(ZoneOffset.UTC)
  private val key = UsageContext(Application.Edusquirrel, Some(WorkbookId("workbook")), UserId("user")).toSyncContext("answer")
  private val otherKey = key.copy(keyForSerialisation = "other")
  private val empty: History = InteractionHistory.empty(TextInteractionFormat)

  private def event(value: Int, seconds: Long, importance: UpdateImportance = UpdateImportance.MAJOR): Event =
    AnswerChangedEvent[TextInteractionFormat.type](value.toString, time.plusSeconds(seconds), importance, EventId(new UUID(0L, s"$value/$seconds/$importance".hashCode.toLong).toString))

  private def ids(events: Event*): Set[EventId] = events.map(_.eventId).toSet

  private def history(events: Event*): History = InteractionHistory(TextInteractionFormat, InteractionEvents(events.toSet))

  private def ref(value: String) = InteractionFormat.referenceOf(TextInteractionFormat, value)

  private case class Read(request: HistoryRequest[SyncContext], strategy: EventSyncStrategy) {
    def queries: Seq[HistoryQuery[SyncContext]] = request.queries
  }

  /** A destination answering like a time-window store: listings send every selected event from the cursor (the
    * latest event time) on in full, details send the requested events.
    */

  /** `local` destinations keep only what they are sent, as a browser store does. */
  private class Destination(local: Boolean = false) extends RemoteHistoryReaderWriter[SyncContext, TextInteractionFormat.type] {
    override def keepsOnlySelection: Boolean = local

    val persisted = State(Map.empty[SyncContext, History])
    val removals = State(List.empty[Map[SyncContext, Set[EventId]]])
    val reads = State(List.empty[Read])
    val writes = State(List.empty[Map[SyncContext, History]])

    private def selected(key: SyncContext, strategy: EventSyncStrategy): Seq[Event] =
      persisted.now().getOrElse(key, empty).cleanWithStrategy(strategy).events.values.toSeq

    private def cursor(events: Seq[Event], from: Option[RemoteCursor]): Option[RemoteCursor] =
      (from.toList ++ events.map(event => RemoteCursor(DefaultSerializer.instantText(event.timestamp)))).maxOption

    def answer(read: Read): HistoryResponse[SyncContext, TextInteractionFormat.type] = read.queries.foldLeft(HistoryResponse.empty) {
      case (response, HistoryQuery.AllKnown(keys)) =>
        val events = keys.map(key => key -> selected(key, read.strategy)).toMap
        response.copy(full = response.full ++ events, cursors = response.cursors ++ events.flatMap((key, all) => cursor(all, None).map(key -> _)))
      case (response, HistoryQuery.StoredSince(cursors)) =>
        val events = cursors.map((key, from) => key -> selected(key, read.strategy).filter(event =>
          RemoteCursor(DefaultSerializer.instantText(event.timestamp)).position >= from.position))
        response.copy(full = response.full ++ events, cursors = response.cursors ++ cursors.flatMap((key, from) => cursor(events(key), Some(from)).map(key -> _)))
      case (response, HistoryQuery.Details(wanted)) =>
        response.copy(full = response.full ++ wanted.map((key, ids) => key -> selected(key, read.strategy).filter(event => ids(event.eventId))))
      case (response, HistoryQuery.Latest(keys)) =>
        response.copy(historyOnlyLatest = response.historyOnlyLatest ++ keys.map(key =>
          key -> history(selected(key, read.strategy) *).latestAnswerEvents.toSeq))
    }

    val readOperation = State[Read => Future[HistoryResponse[SyncContext, TextInteractionFormat.type]]](read => Future.successful(answer(read)))
    /** Persists the writes and acknowledges each sent event the destination holds afterwards. */
    val writeOperation = State[Map[SyncContext, History] => Future[SyncSuccess[EventId]]](values => {
      val previous = persisted.now()
      persisted.update(current => values.foldLeft(current) { case (merged, (key, history)) =>
        merged.updated(key, merged.getOrElse(key, empty).mergeWith(history))
      })
      Future.successful(values.map { (key, history) =>
        SyncSuccess.immutable(history.events.ids, previous.get(key).fold(Set.empty)(_.events.ids), persisted.now()(key).events.ids)
      }.foldLeft(SyncSuccess.emptyNow[EventId]())(_.combine(_)))
    })
    val reader = new RemoteHistoryDataReader[SyncContext, TextInteractionFormat.type] {
      def fetch(logger: SyncLogger, request: HistoryRequest[SyncContext], strategy: EventSyncStrategy)
      : Future[HistoryResponse[SyncContext, TextInteractionFormat.type]] = {
        val read = Read(request, strategy)
        reads.update(_ :+ read)
        readOperation.now()(read)
      }

      override def flush(logger: SyncLogger, forceFlush: Boolean): Unit = flushOperation.now()()
    }
    val writer = new RemoteHistoryDataWriter[SyncContext, TextInteractionFormat.type] {
      def writeAll(logger: SyncLogger, values: Map[SyncContext, History], removed: Map[SyncContext, Set[EventId]]): Future[SyncSuccess[EventId]] = {
        writes.update(_ :+ values)
        removals.update(_ :+ removed)
        val held = persisted.now()
        persisted.update(_.map((key, history) => key -> history.copy(events = history.events.selecting(event => !removed.getOrElse(key, Set.empty)(event.eventId)))))
        val gone = removed.flatMap((key, ids) => ids.intersect(held.get(key).fold(Set.empty)(_.events.ids))).toSet
        writeOperation.now()(values).map(_.combine(SyncSuccess.removed(gone)))
      }

      override def flush(logger: SyncLogger, forceFlush: Boolean): Unit = flushOperation.now()()
    }
    val flushOperation = State[() => Unit](() => ())
  }

  private def full(events: (SyncContext, List[Event])*): HistoryResponse[SyncContext, TextInteractionFormat.type] =
    HistoryResponse(Map.empty, events.toMap, Map.empty, Map.empty)

  /** Reads every event of `keys` again, as on start-up. */
  private def readAll(control: Cache, keys: SyncContext*): Future[Unit] = control.refresh(keys.toSet, Instant.MAX)

  /** Reads what was stored since the last read, once a full comparison was made. */
  private def readNew(control: Cache, keys: SyncContext*): Future[Unit] = control.refresh(keys.toSet, Instant.MIN)

  private def cache(destinations: (Destination, EventSyncStrategy)*): Cache = RemoteHistoryCache(TextInteractionFormat, logger, destinations)

  private def local(cache: Cache, historyKey: SyncContext = key): History = cache.histories(historyKey)

  private def reportOf(cache: Cache, historyKey: SyncContext = key) = cache.reports(historyKey)

  private def syncingEverything(destination: Destination): Cache = cache(destination -> EventSyncStrategy.SYNC_EVERYTHING)

  test("local histories merge without IO and reports select pending events per destination") {
    val latestOnly = new Destination
    val all = new Destination
    val control = cache(latestOnly -> EventSyncStrategy.SYNC_LAST, all -> EventSyncStrategy.SYNC_EVERYTHING)
    val major = event(1, 1)
    val minor = event(2, 2, UpdateImportance.MINOR)
    control.mergeLocal(Map(key -> history(major)))
    control.mergeLocal(Map(key -> history(minor)))
    val report = reportOf(control)
    assertEquals(local(control).events.values, Set(major, minor))
    assertEquals(report.pendingWrites(latestOnly).events.values, Set(minor))
    assertEquals(report.pendingWrites(all).events.values, Set(major, minor))
    assertEquals(report.syncedDestinations, Set.empty)
    assertEquals(all.reads.now(), Nil)
    assertEquals(all.writes.now(), Nil)
  }

  test("a first read lists every event; later reads list those stored since the cursor, inclusively") {
    val destination = new Destination
    val first = event(1, 5)
    val tied = event(2, 5)
    val newer = event(3, 6)
    destination.persisted.set(Map(key -> history(first)))
    val control = syncingEverything(destination)
    readNew(control, key, otherKey).flatMap { _ =>
      assertEquals(destination.reads.now().head.queries, Seq(HistoryQuery.AllKnown(Set(key, otherKey))))
      assertEquals(local(control, otherKey), empty, "an empty answer is an empty history")
      assert(reportOf(control, otherKey).lastKnownValues(destination).fullComparisonCompleted.nonEmpty)
      destination.persisted.set(Map(key -> history(first, tied, newer)))
      readNew(control, key)
    }.map { _ =>
      assertEquals(destination.reads.now().last.queries,
        Seq(HistoryQuery.StoredSince(Map(key -> RemoteCursor(DefaultSerializer.instantText(time.plusSeconds(5)))))))
      assertEquals(local(control).events.values, Set(first, tied, newer))
      assertEquals(reportOf(control).lastKnownValues(destination).cursor.map(_.position),
        Some(DefaultSerializer.instantText(time.plusSeconds(6))))
    }
  }

  test("each destination receives its own strategy for both reads and delta writes") {
    val latest = new Destination
    val all = new Destination
    val initial = history(event(1, 1), event(2, 2), event(3, 3, UpdateImportance.MINOR))
    latest.persisted.set(Map(key -> initial))
    all.persisted.set(Map(key -> initial))
    val control = cache(latest -> EventSyncStrategy.SYNC_LAST, all -> EventSyncStrategy.SYNC_EVERYTHING)
    readAll(control, key).flatMap { _ =>
      assertEquals(latest.reads.now().head.strategy, EventSyncStrategy.SYNC_LAST)
      assertEquals(reportOf(control).lastKnownValues(latest).knownEventIds, ids(event(3, 3, UpdateImportance.MINOR)))
      control.requestStoreToAll(Map(key -> history(event(4, 4), event(5, 5, UpdateImportance.MINOR))))
    }.flatMap(_ => readNew(control, key)).map { _ =>
      assertEquals(latest.writes.now().last(key).events.values, Set(event(5, 5, UpdateImportance.MINOR)))
      assertEquals(all.writes.now().last(key).events.values, Set(event(4, 4), event(5, 5, UpdateImportance.MINOR)))
    }
  }

  test("a start-up read asks only for the latest answers of keys never listed, and nothing once they are listed") {
    val destination = new Destination
    val latest = event(3, 3)
    destination.persisted.set(Map(key -> history(event(1, 1), event(2, 2), latest)))
    val control = cache(destination -> EventSyncStrategy.SYNC_EVERYTHING)
    control.readLatest(Set(key)).flatMap { _ =>
      assertEquals(destination.reads.now().map(_.queries), List(Seq(HistoryQuery.Latest(Set(key)))))
      assertEquals(local(control).events.values, Set(latest))
      readAll(control, key)
    }.flatMap(_ => control.readLatest(Set(key))).map { _ =>
      assertEquals(local(control).events.values, Set(event(1, 1), event(2, 2), latest))
      assertEquals(destination.reads.now().size, 2, "a listed key is not asked for its latest answer again")
    }
  }

  test("a read merges the latest answer with its feedback first, then the older events in chunks") {
    val destination = new Destination
    val older = (1 to 450).map(index => event(index, index))
    val latest = event(1000, 1000)
    destination.persisted.set(Map(key -> history((older :+ latest) *), otherKey -> history(event(5, 5))))
    val sizes = State(List.empty[Map[SyncContext, Int]])
    val state = State(RemoteHistoryCache.CacheState.empty[SyncContext, TextInteractionFormat.type, Destination](Set(destination)))
    val recording = new RemoteHistoryCache.CacheStore[SyncContext, TextInteractionFormat.type, Destination] {
      def now() = state.now()

      def update(transition: RemoteHistoryCache.CacheState[SyncContext, TextInteractionFormat.type, Destination] => RemoteHistoryCache.CacheState[SyncContext, TextInteractionFormat.type, Destination]): Unit = {
        state.update(transition)
        sizes.update(_ :+ state.now().histories.view.mapValues(_.size).toMap)
      }
    }
    val control = new RemoteHistoryCache(TextInteractionFormat, logger, Seq(destination -> EventSyncStrategy.SYNC_EVERYTHING), recording,
      RemoteHistoryCache.holdingAll)
    readAll(control, key, otherKey).map { _ =>
      assertEquals(sizes.now().head, Map(key -> 1, otherKey -> 1), "the latest answers arrive at once")
      assertEquals(sizes.now().map(_(key)), List(1, 201, 401, 451), "the others in chunks")
      assertEquals(local(control).events.values, (older :+ latest).toSet)
      assertEquals(destination.reads.now().size, 1, "nothing is loaded again")
    }
  }

  test("a store that keeps only its selection is told to remove what it holds beyond it; a server keeps everything") {
    val browser = new Destination(local = true)
    val server = new Destination
    val initial = history(event(1, 1), event(2, 2))
    browser.persisted.set(Map(key -> initial))
    server.persisted.set(Map(key -> initial))
    val control = cache(browser -> EventSyncStrategy.SYNC_LAST, server -> EventSyncStrategy.SYNC_SETTLED)
    readAll(control, key).flatMap { _ =>
      // Only events the local history holds are removed: event 1, held by the browser, is not loaded as SYNC_LAST.
      control.requestStoreToAll(Map(key -> history(event(3, 3))))
    }.map { _ =>
      assertEquals(browser.persisted.now()(key).events.values, Set(event(1, 1), event(3, 3)))
      assertEquals(browser.removals.now(), List(Map(key -> ids(event(2, 2)))))
      assertEquals(reportOf(control).lastKnownValues(browser).knownEventIds, ids(event(3, 3)))
      assertEquals(server.persisted.now()(key).events.values, Set(event(1, 1), event(2, 2), event(3, 3)))
      assertEquals(server.removals.now(), List(Map.empty))
    }
  }

  test("content only reported is loaded once, from the first destination reporting it; statuses derive per destination") {
    val first = new Destination
    val second = new Destination
    val shared = event(1, 1)
    val onlySecond = event(2, 2)
    val mine = event(3, 3)
    first.persisted.set(Map(key -> history(shared)))
    second.persisted.set(Map(key -> history(shared, onlySecond)))
    // Both destinations only report their events when listing.
    Seq(first, second).foreach(destination => destination.readOperation.set(read => Future.successful {
      val answered = destination.answer(read)
      if read.queries.exists(_.isInstanceOf[HistoryQuery.Details[?]]) then answered
      else answered.copy(full = Map.empty, metadataOnly = answered.full.map((key, events) => key -> events.map(metadataOf)))
    }))
    val control = cache(first -> EventSyncStrategy.SYNC_EVERYTHING, second -> EventSyncStrategy.SYNC_EVERYTHING)
    control.mergeLocal(Map(key -> history(mine)))
    readAll(control, key).map { _ =>
      assertEquals(local(control).events.values, Set(shared, onlySecond, mine))

      def details(destination: Destination) = destination.reads.now().flatMap(_.queries).collect { case HistoryQuery.Details(events) => events }

      assertEquals(details(first), List(Map(key -> ids(shared))))
      assertEquals(details(second), List(Map(key -> ids(onlySecond))))
      assertEquals(first.reads.now().head.request.latestFullyKnown(key), ids(mine), "the latest answer is named as known")
      assertEquals(reportOf(control).statuses(first), Map(shared.eventId -> EventSyncStatus.Synced,
        onlySecond.eventId -> EventSyncStatus.LocalOnly, mine.eventId -> EventSyncStatus.LocalOnly))
    }
  }

  test("a destination that fails to deliver details leaves them to the next one reporting them") {
    val failing = new Destination
    val healthy = new Destination
    val shared = event(1, 1)
    Seq(failing, healthy).foreach(_.persisted.set(Map(key -> history(shared))))
    // Both only list the event; its content has to be asked for.
    val listing = Future.successful(HistoryResponse[SyncContext, TextInteractionFormat.type](Map.empty, Map.empty, Map(key -> Seq(metadataOf(shared))), Map.empty))
    failing.readOperation.set(read =>
      if read.queries.exists(_.isInstanceOf[HistoryQuery.Details[?]]) then Future.failed(IllegalStateException("offline")) else listing)
    healthy.readOperation.set(read =>
      if read.queries.exists(_.isInstanceOf[HistoryQuery.Details[?]]) then Future.successful(healthy.answer(read)) else listing)
    val control = cache(failing -> EventSyncStrategy.SYNC_EVERYTHING, healthy -> EventSyncStrategy.SYNC_EVERYTHING)
    readAll(control, key).failed.map { error =>
      assertEquals(error.getMessage, "offline")
      assertEquals(local(control).events.values, Set(shared))
    }
  }

  test("events the local history discarded are not loaded again") {
    val destination = new Destination
    val draft = event(1, 1, UpdateImportance.TEMPORARY)
    val answer = event(2, 2)
    destination.persisted.set(Map(key -> history(draft)))
    val control = syncingEverything(destination)
    readAll(control, key).flatMap { _ =>
      control.mergeLocal(Map(key -> history(answer)))
      assertEquals(local(control).events.values, Set(answer), "the newer answer replaces the draft")
      readAll(control, key)
    }.map { _ =>
      assertEquals(destination.reads.now().flatMap(_.queries).collect { case details: HistoryQuery.Details[?] => details }, Nil)
      assertEquals(reportOf(control).statuses(destination).get(draft.eventId), None)
    }
  }

  test("acknowledged and read events are not resent, and missing older offline events are still written") {
    val destination = new Destination
    val control = syncingEverything(destination)
    val newer = event(2, 20)
    val read = event(3, 30)
    val older = event(1, 1)
    control.requestStoreToAll(Map(key -> history(newer))).flatMap(_ => control.storeAll()).flatMap { _ =>
      assertEquals(destination.writes.now().size, 1, "an acknowledged event is not sent again")
      destination.persisted.update(_.updated(key, history(newer, read)))
      readAll(control, key)
    }.flatMap(_ => control.storeAll()).flatMap { _ =>
      assertEquals(destination.writes.now().size, 1, "events read from the destination are not sent again")
      control.requestStoreToAll(Map(key -> history(older)))
    }.map { _ =>
      assertEquals(destination.writes.now().last(key).events.values, Set(older))
      assertEquals(destination.persisted.now()(key).events.values, Set(older, newer, read))
    }
  }

  test("a committed write acknowledgment makes its sent events known without counting as a read") {
    val destination = new Destination
    val control = syncingEverything(destination)
    val pending = State(Option.empty[Promise[SyncSuccess[EventId]]])
    val persist = destination.writeOperation.now()
    destination.writeOperation.set { values =>
      val acknowledged = Promise[SyncSuccess[EventId]]()
      pending.set(Some(acknowledged))
      acknowledged.future.flatMap(_ => persist(values))
    }
    val writing = control.requestStoreToAll(Map(key -> history(event(100, 100))))
    assertEquals(reportOf(control).lastKnownValues, Map.empty, "a requested write is not evidence that it was stored")
    assertEquals(reportOf(control).syncedDestinations, Set.empty)
    pending.now().foreach(_.success(SyncSuccess.emptyNow()))
    writing.map { _ =>
      val known = reportOf(control).lastKnownValues(destination)
      assertEquals(known.knownEventIds, ids(event(100, 100)))
      assertEquals((known.lastRead, known.cursor, known.fullComparisonCompleted), (None, None, None))
      assertEquals(reportOf(control).syncedDestinations, Set(destination))
      assertEquals(destination.reads.now(), Nil)
    }
  }

  test("an acknowledgment confirms only the sent events it names") {
    val destination = new Destination
    val control = syncingEverything(destination)
    val stored = event(1, 1)
    val dropped = event(2, 2)
    destination.writeOperation.set(_ => Future.successful(
      SyncSuccess.emptyNow[EventId]().copy(elementsAdded = ids(stored, event(9, 9)))))
    control.requestStoreToAll(Map(key -> history(stored, dropped))).map { _ =>
      assertEquals(reportOf(control).lastKnownValues(destination).knownEventIds, ids(stored))
      assertEquals(reportOf(control).pendingWrites(destination).events.values, Set(dropped))
    }
  }

  test("received events that miss a field are discarded with one warning before any comparison; the others merge and store") {
    val destination = new Destination
    val out = BasicLogger()
    val control = RemoteHistoryCache(TextInteractionFormat, SyncLogger(out), Seq(destination -> EventSyncStrategy.SYNC_EVERYTHING))
    val complete = event(2, 2)

    def answer(value: String, at: Instant, importance: UpdateImportance, id: EventId = EventId.random()): Event =
      AnswerChangedEvent[TextInteractionFormat.type](value, at, importance, id)

    val incomplete = List[Event](null, answer("2", null, UpdateImportance.MAJOR), answer(null, time, UpdateImportance.MAJOR),
      answer("2", time, null), answer("2", time, UpdateImportance.MAJOR, null))
    control.mergeLocal(Map(key -> history(event(1, 1))))
    destination.readOperation.set(_ => Future.successful(full(key -> (incomplete.take(3) ++ (complete :: incomplete.drop(3))))))
    readAll(control, key).flatMap { _ =>
      assertEquals(local(control).events.values, Set(event(1, 1), complete))
      assertEquals(local(control).cleanedHistory().latestAnswer.map(_.value), Some("2"))
      assertEquals(out.getOut().split("Recovered from exception by: Discarded 5 incomplete events of").length - 1, 1)
      control.storeAll()
    }.map(_ => assertEquals(destination.persisted.now()(key).events.values, Set(event(1, 1)), "the local event is written; the read one is known"))
  }

  test("failed and synchronously throwing reads retain their cursor and can be retried") {
    val destination = new Destination
    val control = syncingEverything(destination)
    val failure = IllegalStateException("offline")
    destination.readOperation.set(_ => throw failure)
    readNew(control, key).failed.flatMap { error =>
      assert(error eq failure)
      assertEquals(control.reports, Map.empty)
      destination.readOperation.set(_ => Future.failed(failure))
      readNew(control, key).failed
    }.flatMap { error =>
      assert(error eq failure)
      destination.readOperation.set(_ => Future.successful(full(key -> List(event(1, 1)))))
      readNew(control, key)
    }.map(_ => assert(destination.reads.now().forall(_.queries == Seq(HistoryQuery.AllKnown(Set(key))))))
  }

  test("failed and lost writes remain pending and are sent again") {
    val destination = new Destination
    val control = syncingEverything(destination)
    val failure = IllegalStateException("offline")
    val persist = destination.writeOperation.now()
    destination.writeOperation.set(_ => throw failure)
    control.requestStoreToAll(Map(key -> history(event(1, 1)))).failed.flatMap { error =>
      assert(error eq failure)
      assertEquals(reportOf(control).syncedDestinations, Set.empty)
      assertEquals(reportOf(control).lastKnownValues.view.mapValues(_.knownEventIds).toMap, Map(destination -> Set.empty[EventId]))
      assertEquals(reportOf(control).lastKnownValues(destination).failedWrite.map(_.cause), Some(FailureCause.Internal),
        "the failed write is remembered for the destination")
      // The destination acknowledges, but names no stored event: the next read finds nothing.
      destination.writeOperation.set(_ => Future.successful(SyncSuccess.emptyNow()))
      control.storeAll().flatMap(_ => readAll(control, key))
    }.flatMap { _ =>
      assertEquals(reportOf(control).syncedDestinations, Set.empty)
      assertEquals(reportOf(control).lastKnownValues(destination).failedWrite, None, "a succeeding write clears the failure")
      assertEquals(reportOf(control).pendingWrites(destination).events.values, Set(event(1, 1)))
      destination.writeOperation.set(persist)
      control.storeAll().flatMap(_ => readAll(control, key))
    }.map { _ =>
      assertEquals(destination.writes.now().size, 3)
      assertEquals(reportOf(control).syncedDestinations, Set(destination))
    }
  }

  test("delayed reads merge with newer local edits instead of overwriting them") {
    val destination = new Destination
    val gate = Promise[HistoryResponse[SyncContext, TextInteractionFormat.type]]()
    destination.readOperation.set(_ => gate.future)
    val control = syncingEverything(destination)
    val reading = readAll(control, key)
    destination.readOperation.set(read => Future.successful(destination.answer(read)))
    control.requestStoreToAll(Map(key -> history(event(2, 2)))).flatMap { _ =>
      gate.success(full(key -> List(event(1, 1))))
      reading
    }.map { _ =>
      assertEquals(local(control).events.values, Set(event(1, 1), event(2, 2)))
      val confirmed = reportOf(control).lastKnownValues(destination)
      assertEquals(confirmed.knownEventIds, ids(event(1, 1), event(2, 2)), "read and acknowledged events are known")
      assertEquals(reportOf(control).pendingWrites(destination).events.values, Set.empty[Event])
    }
  }

  test("overlapping reads may finish in reverse order without losing events or moving the cursor backwards") {
    val destination = new Destination
    val first = Promise[HistoryResponse[SyncContext, TextInteractionFormat.type]]()
    val second = Promise[HistoryResponse[SyncContext, TextInteractionFormat.type]]()

    def at(seconds: Long) = RemoteCursor(DefaultSerializer.instantText(time.plusSeconds(seconds)))

    destination.readOperation.set(_ => first.future)
    val control = syncingEverything(destination)
    val olderRead = readAll(control, key)
    destination.readOperation.set(_ => second.future)
    val newerRead = readAll(control, key)
    second.success(full(key -> List(event(2, 2))).copy(cursors = Map(key -> at(2))))
    newerRead.flatMap { _ =>
      first.success(full(key -> List(event(1, 1))).copy(cursors = Map(key -> at(1))))
      olderRead
    }.map { _ =>
      assertEquals(local(control).events.values, Set(event(1, 1), event(2, 2)))
      assertEquals(reportOf(control).lastKnownValues(destination).cursor, Some(at(2)))
    }
  }

  test("an acknowledged write confirms the events it sent and does not hide newer local events") {
    val destination = new Destination
    val gate = Promise[Unit]()
    val persist = destination.writeOperation.now()
    destination.writeOperation.set(values => gate.future.flatMap(_ => persist(values)))
    val control = syncingEverything(destination)
    val writing = control.requestStoreToAll(Map(key -> history(event(1, 1))))
    control.mergeLocal(Map(key -> history(event(2, 2))))
    gate.success(())
    writing.flatMap { _ =>
      val report = reportOf(control)
      assertEquals(report.lastKnownValues(destination).knownEventIds, ids(event(1, 1)))
      assertEquals(report.pendingWrites(destination).events.values, Set(event(2, 2)))
      control.storeAll()
    }.map(_ => assertEquals(destination.writes.now().last(key).events.values, Set(event(2, 2))))
  }

  test("buffered writers receive their requests before the cache flushes them") {
    val queued = State(Option.empty[(Map[SyncContext, History], Promise[SyncSuccess[EventId]])])
    val destination = new Destination {
      override val writer = new RemoteHistoryDataWriter[SyncContext, TextInteractionFormat.type] {
        def writeAll(logger: SyncLogger, values: Map[SyncContext, History], removed: Map[SyncContext, Set[EventId]]) = {
          val promise = Promise[SyncSuccess[EventId]]()
          writes.update(_ :+ values)
          queued.set(Some((values, promise)))
          promise.future
        }

        override def flush(logger: SyncLogger, forceFlush: Boolean): Unit = if forceFlush then {
          val pending = queued.now()
          queued.set(None)
          pending.foreach((values, promise) => promise.completeWith(writeOperation.now()(values)))
        }
      }
    }
    val control = syncingEverything(destination)
    val first = control.requestStoreToAll(Map(key -> history(event(1, 1))))
    assert(!first.isCompleted)
    control.flush(true)
    first.flatMap(_ => control.requestStoreToAll(Map(key -> history(event(2, 2))), forceFlush = true)).flatMap { _ =>
      assertEquals(queued.now(), None)
      readAll(control, key)
    }.map(_ => assertEquals(reportOf(control).syncedDestinations, Set(destination)))
  }

  test("grading and scaffolding events advance the read cursor and synchronize as independent deltas") {
    import it.evadid.workbook.abstractions.FeedbackEntity
    import it.evadid.workbook.abstractions.grading.*
    import it.evadid.workbook.abstractions.scaffolding.Hint
    import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackRecord}
    import it.evadid.core.datastructures.language.LanguageMap
    val grader = new WorkbookInteractionGrader[String, Unit] {
      override val persistedName = "RemoteCacheTestGrader"
      override val key = "cache-test-grader"
      override val importance = GradingImportance.REQUIRED_TEST
      override val runningBehavior = FeedbackRunningBehavior.RUN_ALWAYS
      override val gradingEntity = FeedbackEntity.TestEntity

      override protected def handleGrading(state: String, context: ExecutionContextInformation)
      : Future[Assessment[Unit]] = throw AssertionError("The cache must not execute graders")
    }
    val grading: Event = FeedbackEndedEvent(FeedbackRecord(InteractionFormat.gradingSource(TextInteractionFormat, grader.reference), ref("1"),
      FeedbackOutcome.Completed(Assessment[it.evadid.workbook.interactions.gpt.chat.MessengerModel](Verdict.Correct)), time.plusSeconds(5)))
    val hints = InteractionFormat.hintSource(TextInteractionFormat, ScaffolderReference("tutor"))
    val scaffolding: Event = FeedbackEndedEvent(FeedbackRecord(hints, ref("1"),
      FeedbackOutcome.Completed(Hint[it.evadid.workbook.abstractions.scaffolding.AdditionalInfoLlmScaffolding](LanguageMap.universalMap("Hint"), FeedbackEntity.LlmEntity, None)), time.plusSeconds(6)))
    val destination = new Destination
    destination.persisted.set(Map(key -> history(event(1, 1), grading, scaffolding)))
    val control = syncingEverything(destination)
    readAll(control, key).flatMap { _ =>
      assertEquals(reportOf(control).lastKnownValues(destination).cursor.map(_.position),
        Some(DefaultSerializer.instantText(time.plusSeconds(6))))
      assertEquals(reportOf(control).lastKnownValues(destination).known(grading.eventId).kind, EventKind.Grading)
      control.requestStoreToAll(Map(key -> history(FeedbackRequestedEvent[TextInteractionFormat.type](hints, ref("1"), time.plusSeconds(7)))))
    }.map { _ =>
      val written = destination.writes.now().last(key).events.values
      assertEquals(written.size, 1)
      assert(written.head.isInstanceOf[FeedbackRequestedEvent[?]])
      assertEquals(local(control).events.values.size, 4)
    }
  }

  test("scheduled full comparisons recover older offline events that incremental reads miss") {
    val destination = new Destination
    val control = syncingEverything(destination)
    val first = event(1, 10)
    val late = event(2, 1)
    destination.persisted.set(Map(key -> history(first)))
    readNew(control, key).flatMap { _ =>
      destination.persisted.set(Map(key -> history(first, late)))
      readNew(control, key)
    }.flatMap { _ =>
      assertEquals(local(control).events.values, Set(first))
      readAll(control, key)
    }.map { _ =>
      assertEquals(destination.reads.now().last.queries, Seq(HistoryQuery.AllKnown(Set(key))))
      assertEquals(local(control).events.values, Set(first, late))
    }
  }

  test("empty requests do no IO; unconfigured destinations fail explicitly") {
    val destination = new Destination
    val control = syncingEverything(destination)
    for {
      _ <- readAll(control)
      _ <- control.storeAll()
      _ = assertEquals(destination.reads.now(), Nil)
      _ = assertEquals(destination.writes.now(), Nil)
      unknown <- control.requestStore(new Destination, Map(key -> empty)).failed
    } yield assert(unknown.isInstanceOf[IllegalArgumentException])
  }

  test("reads restore events from available destinations independently of an unavailable peer") {
    val available = new Destination
    val unavailable = new Destination
    val saved = event(1, 1)
    available.persisted.set(Map(key -> history(saved)))
    unavailable.readOperation.set(_ => Future.failed(IllegalStateException("offline")))
    val control = cache(unavailable -> EventSyncStrategy.SYNC_EVERYTHING, available -> EventSyncStrategy.SYNC_EVERYTHING)
    readAll(control, key).failed.map { error =>
      assertEquals(local(control).events.values, Set(saved))
      assertEquals(error.getMessage, "offline")
      assertEquals(reportOf(control).lastKnownValues.get(unavailable), None)
    }
  }

  test("sync confirmation tracks the latest answer and associated lifecycle events, not all historical writes") {
    import it.evadid.workbook.abstractions.FeedbackEntity.LlmEntity
    val destination = new Destination
    val control = cache(destination -> EventSyncStrategy.SYNC_LAST)
    val old = event(1, 1, UpdateImportance.MINOR)
    val current = event(2, 2, UpdateImportance.MINOR)
    val pending: Event = FeedbackRequestedEvent[TextInteractionFormat.type](InteractionFormat.hintSource(TextInteractionFormat, ScaffolderReference("tutor")), ref("2"), time.plusSeconds(3))
    val initial = history(old, current, pending)
    control.requestStoreToAll(Map(key -> initial)).flatMap(_ => readNew(control, key)).flatMap { _ =>
      assertEquals(destination.persisted.now()(key).events.values, Set(current, pending))
      assertEquals(reportOf(control).syncedDestinations, Set(destination))
      val newPending: Event = FeedbackRequestedEvent[TextInteractionFormat.type](InteractionFormat.hintSource(TextInteractionFormat, ScaffolderReference("tutor")), ref("2"), time.plusSeconds(4))
      control.mergeLocal(Map(key -> history(newPending)))
      assertEquals(reportOf(control).syncedDestinations, Set.empty)
      control.storeAll()
    }.flatMap { _ =>
      assertEquals(reportOf(control).syncedDestinations, Set(destination), "the acknowledgment confirms the new event")
      assertEquals(destination.writes.now().last(key).size, 1)
      control.storeAll()
    }.map(_ => assertEquals(destination.writes.now().size, 2))
  }

  test("a newer page default never replaces the restored answer for selection or sync confirmation") {
    val destination = new Destination
    val control = cache(destination -> EventSyncStrategy.SYNC_LAST)
    val restored = event(1, 1)
    val pageDefault = event(0, 10, UpdateImportance.DEFAULT)
    control.requestStoreToAll(Map(key -> history(restored, pageDefault))).flatMap(_ => readNew(control, key)).map { _ =>
      assertEquals(destination.persisted.now()(key).events.values, Set(restored))
      assertEquals(reportOf(control).syncedDestinations, Set(destination))
    }
  }


  // MALFORMED RESPONSES

  /** A cache of `destinations` that records what it reports. */
  private def recording(destinations: Destination*): (Cache, BasicLogger) = {
    val recorded = BasicLogger()
    (RemoteHistoryCache(TextInteractionFormat, SyncLogger(recorded), destinations.map(_ -> EventSyncStrategy.SYNC_EVERYTHING)), recorded)
  }

  private def recovered(logger: BasicLogger, by: String): Unit =
    assert(logger.getOut().contains(s"Recovered from exception by: $by"), logger.getOut())

  test("received events whose IDs name different local or received events are discarded and reported; the others are merged") {
    val destination = new Destination
    val (control, logged) = recording(destination)
    val mine = event(1, 1)
    val corrupt = AnswerChangedEvent[TextInteractionFormat.type]("changed", mine.timestamp, UpdateImportance.MAJOR, mine.eventId)
    val first = event(3, 3)
    val twin = AnswerChangedEvent[TextInteractionFormat.type]("twin", first.timestamp, UpdateImportance.MAJOR, first.eventId)
    control.mergeLocal(Map(key -> history(mine)))
    destination.readOperation.set(_ => Future.successful(full(key -> List(corrupt, first, twin, event(2, 2)))))
    readAll(control, key).map { _ =>
      assertEquals(local(control).events.values, Set(mine, event(2, 2)))
      assertEquals(reportOf(control).lastKnownValues(destination).knownEventIds, ids(event(2, 2)))
      recovered(logged, s"Discarded 3 events of $key received from")
    }
  }

  test("a missing event list reads as empty and a missing event is discarded and reported; the other events and keys arrive") {
    val destination = new Destination
    val (control, logged) = recording(destination)
    control.mergeLocal(Map(key -> history(event(1, 1))))
    destination.readOperation.set(_ => Future.successful(full(key -> null, otherKey -> List(event(2, 2), null))))
    readAll(control, key, otherKey).flatMap { _ =>
      assertEquals(local(control).events.values, Set(event(1, 1)), "the local history stays")
      assertEquals(local(control, otherKey).events.values, Set(event(2, 2)), "the other events of the list arrive")
      assert(!logged.getOut().contains(s"of $key"), "a missing list is an empty one, as for a missing key")
      recovered(logged, s"Discarded 1 incomplete events of $otherKey received from")
      destination.readOperation.set(_ => Future.successful(full(otherKey -> List(event(3, 3)))))
      readAll(control, otherKey)
    }.map(_ => assertEquals(local(control, otherKey).events.values, Set(event(2, 2), event(3, 3)), "a later read is merged"))
  }

  test("a destination that fails to flush is reported; the others flush and reads and writes complete") {
    val failing = new Destination
    val healthy = new Destination
    val flushed = State(0)
    val (control, logged) = recording(failing, healthy)
    failing.flushOperation.set(() => throw IllegalStateException("no network"))
    healthy.flushOperation.set(() => flushed.update(_ + 1))
    healthy.persisted.set(Map(key -> history(event(1, 1))))
    control.flush()
    assertEquals(flushed.now(), 2, "the healthy writer and reader were flushed")
    recovered(logged, "Could not flush the requests to")
    control.refresh(Set(key), Instant.MAX, forceFlush = true).flatMap(_ => control.requestStoreToAll(Map(key -> history(event(2, 2))), forceFlush = true)).map { _ =>
      assertEquals(local(control).events.values, Set(event(1, 1), event(2, 2)))
      assertEquals(failing.persisted.now()(key).events.values, Set(event(1, 1), event(2, 2)))
    }
  }
}
