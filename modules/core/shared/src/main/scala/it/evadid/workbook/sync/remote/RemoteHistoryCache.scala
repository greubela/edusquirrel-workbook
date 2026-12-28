package it.evadid.workbook.sync.remote


import it.evadid.core.datastructures.state.State
import it.evadid.workbook.sync.remote.RemoteHistoryCache.*
import it.evadid.core.util.logging.derived.SyncLogger
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.sync.{EventSyncStrategy, WriteFailure}
import it.evadid.workbook.history.{AnswerNavigation, HistoryHolding, InteractionHistory}
import it.evadid.workbook.model.InteractionEntry
import it.evadid.workbook.control.SyncPhases
import it.evadid.core.util.concurrent.NextTask
import it.evadid.workbook.history.events.{EventId, EventMetadata, InteractionEvent, InteractionEvents}
import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success, Try}

/** Typed additive cache used by workbook synchronization.
  *
  * The cache holds each history's content once and, per destination, the metadata of the events the destination is
  * known to hold ([[DestinationKnowledge]]); an event's status at a destination derives from both
  * ([[CacheState.statuses]]). An event becomes known when a read reports it or when a committed write acknowledges it
  * ([[it.evadid.workbook.sync.SyncSuccess.elementsStored]]); a requested write alone is not evidence. A store sends the
  * strategy's selection minus the known events; the buffered writer merges repeated requests until it flushes. Lost or
  * failed writes stay unconfirmed and are resent; a failed write is remembered per destination and key
  * ([[DestinationKnowledge.failedWrite]]) until a write of that key to that destination succeeds.
  *
  * A refresh asks every destination which events it holds; the content of events held nowhere locally that `holding`
  * wants ([[it.evadid.workbook.history.HistoryHolding]]) is then asked for by ID from the first destination, in the
  * given order, that reports them; the others stay known by their metadata ([[CacheState.metadataHistory]]). A read's latest answers with their
  * feedback are merged at once; its other events follow in later tasks, [[RemoteHistoryCache.chunkSize]] at a time,
  * each chunk checked on its own. Events not yet merged are not held locally, so no write removes them.
  *
  * Results for a destination that the state no longer tracks are ignored, so a replaced connection cannot change
  * its successor. A received history that `validate` rejects is reported and discarded.
  */
final class RemoteHistoryCache[K, F <: InteractionFormat, RW <: RemoteHistoryReaderWriter[K, F]](
    format: F, syncLogger: SyncLogger, cacheStrategies: Seq[(RW, EventSyncStrategy)],
    state: CacheStore[K, F, RW], holding: Holding[K, F, RW],
    validate: InteractionHistory[F] => Try[Unit] = (_: InteractionHistory[F]) => Success(())) {
  private given ExecutionContext = ExecutionContext.global

  private type History = InteractionHistory[F]
  private val destinations: Seq[RW] = cacheStrategies.map(_._1).distinct
  private val strategies: Map[RW, EventSyncStrategy] = cacheStrategies.toMap

  def histories: Map[K, History] = state.now().histories

  /** Per key: the local history, what each destination is known to hold, what it misses and whether it is confirmed. */
  def reports: Map[K, CacheReportForKey[K, F, RW]] = {
    val current = state.now()
    current.histories.map { (key, history) =>
      val known = current.destinations.flatMap((cache, values) => values.get(key).map(cache -> _))

      def knownIds(cache: RW): Set[EventId] = known.get(cache).fold(Set.empty)(_.knownEventIds)

      val pending = destinations.map(cache => cache -> missing(history, knownIds(cache), strategies(cache))).toMap
      key -> CacheReportForKey(key, history, known, pending, current.confirmedDestinations(key).intersect(destinations.toSet),
        destinations.map(cache => cache -> current.statuses(cache, key)).toMap)
    }
  }

  /** The events of `key` that a destination misses ([[missing]]): they stay held until every destination has them. */
  def unconfirmed(key: K, current: CacheState[K, F, RW] = state.now()): Set[EventId] = current.histories.get(key).fold(Set.empty[EventId]) { history =>
    destinations.flatMap(cache => missing(history, current.knownAt(cache, key).fold(Set.empty)(_.knownEventIds), strategies(cache)).events.ids).toSet
  }

  private def missing(local: History, known: Set[EventId], strategy: EventSyncStrategy): History =
    InteractionHistory(format, local.events.selecting(strategy.selectEvents(local.events.values, local.stateOf).filterNot(event => known(event.eventId))))

  /** The complete events of `received` ([[InteractionEvents.missingField]]); the others are reported and left out
    * before anything compares or reads them.
    */
  private def complete(cache: RW, key: K, received: Seq[InteractionEvent[F]]): Seq[InteractionEvent[F]] = {
    val checked = received.map(event => event -> InteractionEvents.missingField(event))
    val missing = checked.flatMap(_._2)
    if missing.nonEmpty then syncLogger.logExceptionWarn(s"Discarded ${missing.size} incomplete events of $key received from $cache",
      IllegalArgumentException(s"They miss ${missing.distinct.mkString(", ")}"))
    checked.collect { case (event, None) => event }
  }

  /** Events are immutable; a received event whose ID names different local or received content is corrupt and left
    * out.
    */
  private def withoutConflicts(cache: RW, key: K, received: Seq[InteractionEvent[F]]): Set[InteractionEvent[F]] = {
    val local = state.now().histories.get(key).fold(Map.empty[EventId, InteractionEvent[F]])(_.events.values.map(event => event.eventId -> event).toMap)
    val ambiguous = received.toSet.groupBy(_.eventId).collect { case (id, events) if events.size > 1 => id }.toSet
    val (conflicting, accepted) = received.toSet.partition(event => ambiguous(event.eventId) || local.get(event.eventId).exists(_ != event))
    if conflicting.nonEmpty then syncLogger.logExceptionWarn(s"Discarded ${conflicting.size} events of $key received from $cache",
      IllegalStateException(s"Their IDs name different events: ${conflicting.map(_.eventId).mkString(", ")}"))
    accepted
  }

  /** Flushes `cache`'s reader or writer; a failing flush is reported and leaves the requests registered with it. */
  private def flushing(cache: RW, operation: => Unit): Unit =
    Try(operation).failed.foreach(error => syncLogger.logExceptionWarn(s"Could not flush the requests to $cache", error))


  def mergeLocal(histories: Map[K, History]): Unit = state.update(_.withLocalHistories(histories))

  // READING

  /** Asks every destination which events of `keys` it holds: all of them where the last full comparison is older than
    * `fullComparisonBefore` (or none was made), otherwise those stored since the last read. Then loads the content of
    * applies the holding rule ([[hold]]). Fails with the first failure once every destination was asked.
    */
  def refresh(keys: Set[K], fullComparisonBefore: Instant, forceFlush: Boolean = false): Future[Unit] = SyncPhases.attempt {
    if forceFlush then flush(true)
    SyncPhases.inOrder(SyncPhases.settled(destinations.map(cache => refreshFrom(cache, keys, fullComparisonBefore, forceFlush))),
      hold(keys, forceFlush))
  }

  /** Asks every destination only for the latest answers with their feedback ([[HistoryQuery.Latest]]) of the keys
    * never read from it (a page that starts), so that the page shows them before [[refresh]] lists the rest.
    */
  def readLatest(keys: Set[K], forceFlush: Boolean = false): Future[Unit] = SyncPhases.attempt {
    if forceFlush then flush(true)
    SyncPhases.settled(destinations.map { cache =>
      val current = state.now()
      val unread = keys.filter(key => current.knownAt(cache, key).forall(_.lastRead.isEmpty))
      fetch(cache, Option.when(unread.nonEmpty)(HistoryQuery.Latest(unread)).toSeq, forceFlush)
    })
  }

  private def refreshFrom(cache: RW, keys: Set[K], fullComparisonBefore: Instant, forceFlush: Boolean): Future[Unit] = SyncPhases.attempt {
    val current = state.now()
    val incremental = keys.flatMap(key => current.knownAt(cache, key)
      .filter(_.fullComparisonCompleted.exists(time => !time.isBefore(fullComparisonBefore)))
      .flatMap(_.cursor).map(key -> _)).toMap
    val all = keys -- incremental.keySet
    val queries = Seq(Option.when(all.nonEmpty)(HistoryQuery.AllKnown(all)),
      Option.when(incremental.nonEmpty)(HistoryQuery.StoredSince(incremental))).flatten
    fetch(cache, queries, forceFlush)
  }

  private def decision(key: K, current: CacheState[K, F, RW]): HistoryHolding.Decision = holding(key, current, unconfirmed(key, current))

  /** Applies the holding rule to `keys`: releases the contents it lets go, then loads those it wants and no local
    * history holds ([[loadDetails]]).
    */
  def hold(keys: Set[K], forceFlush: Boolean = false): Future[Unit] = SyncPhases.attempt {
    keys.foreach(key => if decision(key, state.now()).release.nonEmpty then
      state.update(current => current.withReleased(key, decision(key, current).release)))
    loadDetails(keys, destinations.toList, forceFlush, (key, current) => decision(key, current).load)
  }

  /** Loads every content of `keys` known and not held, for readers of all answers (graders that read the history,
    * submissions, exports); the holding rule releases them again later.
    */
  def loadAll(keys: Set[K], forceFlush: Boolean = false): Future[Unit] =
    SyncPhases.attempt(loadDetails(keys, destinations.toList, forceFlush, (key, current) => current.metadataHistory(key).keySet))

  /** Asks each destination in turn for the content of the events `wanted` asks for that it reports and no destination
    * before it delivered, so that every event's content is asked for once, from the first destination that holds it; a
    * destination that fails leaves its events to the next. Events the local history discarded are not asked for again.
    */
  private def loadDetails(keys: Set[K], remaining: List[RW], forceFlush: Boolean,
      wanted: (K, CacheState[K, F, RW]) => Set[EventId]): Future[Unit] = remaining match {
    case Nil => Future.unit
    case cache :: rest =>
      val current = state.now()
      val asked = keys.flatMap(key => Some(current.remoteOnly(cache, key).intersect(wanted(key, current))).filter(_.nonEmpty).map(key -> _)).toMap
      val loading = if asked.isEmpty then Future.unit else fetch(cache, Seq(HistoryQuery.Details(asked)), forceFlush)
      SyncPhases.inOrder(loading, loadDetails(keys, rest, forceFlush, wanted))
  }

  private def fetch(cache: RW, queries: Seq[HistoryQuery[K]], forceFlush: Boolean): Future[Unit] = SyncPhases.attempt {
    val keys = HistoryRequest(queries, Map.empty).keys
    if keys.isEmpty then Future.unit else {
      val pending = cache.reader.fetch(syncLogger, HistoryRequest(queries, state.now().latestFullyKnown(keys)), strategies(cache))
      flushing(cache, cache.reader.flush(syncLogger, forceFlush))
      pending.flatMap { response =>
        if InteractionEntry.isMissing(response) then throw IllegalStateException(s"$cache answered no histories")
        val completed = Instant.now()
        // Each key is read on its own: a malformed history (e.g. a missing event) is discarded without hiding the others.
        val received = keys.flatMap(key => receivedEvents(cache, key, response).map(key -> _)).toMap
        val reported = keys.map(key => key -> Option(response.metadataOnly).flatMap(_.get(key)).filterNot(InteractionEntry.isMissing)
          .getOrElse(Nil).filterNot(InteractionEntry.isMissing)).toMap
        val listed = queries.flatMap {
          case HistoryQuery.AllKnown(all) => all.map(_ -> true)
          case HistoryQuery.StoredSince(cursors) => cursors.keySet.map(_ -> false)
          case HistoryQuery.Details(_) | HistoryQuery.Latest(_) => Nil
        }.toMap
        val cursors = Option(response.cursors).getOrElse(Map.empty[K, RemoteCursor]).filter((key, cursor) => listed.contains(key) && !InteractionEntry.isMissing(cursor))
        // The latest answers with their feedback are merged at once, the other events in later tasks, a chunk at a time,
        // so that a long history does not hold up the page; the read completes once all are merged.
        val split = received.map((key, events) => key -> latestFirst(events))
        state.update(withFetched(_, cache, accepted(cache, split.map((key, parts) => key -> parts._1)), reported, listed, cursors, completed))
        chunks(split.map((key, parts) => key -> parts._2)).foldLeft(Future.unit)((before, chunk) => before.flatMap(_ => NextTask()).map(_ =>
          state.update(withFetched(_, cache, accepted(cache, chunk), Map.empty, Map.empty, Map.empty, completed))))
      }
    }
  }.andThen { case Failure(error) => syncLogger.logExceptionWarn(s"Could not fetch event histories from $cache", error) }

  /** The complete events `response` holds for `key`; None (reported) when they cannot be read. */
  private def receivedEvents(cache: RW, key: K, response: HistoryResponse[K, F]): Option[Seq[InteractionEvent[F]]] = Try {
    def events(part: Map[K, Seq[InteractionEvent[F]]]): Seq[InteractionEvent[F]] =
      Option(part).flatMap(_.get(key)).filterNot(InteractionEntry.isMissing).getOrElse(Nil)

    complete(cache, key, events(response.historyOnlyLatest) ++ events(response.full))
  }.fold(error => {
    syncLogger.logExceptionWarn(s"Discarded the history of $key received from $cache: it is malformed", error)
    None
  }, Some(_))

  /** `events` split into the latest answer with its feedback events and the others. */
  private def latestFirst(events: Seq[InteractionEvent[F]]): (Seq[InteractionEvent[F]], Seq[InteractionEvent[F]]) = {
    val latest = Try(InteractionHistory(format, InteractionEvents(events.toSet)).latestAnswerEvents.map(_.eventId)).getOrElse(Set.empty)
    events.partition(event => latest(event.eventId))
  }

  /** `older` in chunks of at most [[RemoteHistoryCache.chunkSize]] events, each key's events in order. */
  private def chunks(older: Map[K, Seq[InteractionEvent[F]]]): List[Map[K, Seq[InteractionEvent[F]]]] =
    older.toList.flatMap((key, events) => events.grouped(RemoteHistoryCache.chunkSize).map(key -> _)).foldLeft(List.empty[Map[K, Seq[InteractionEvent[F]]]]) {
      case (current :: done, (key, events)) if current.values.map(_.size).sum + events.size <= RemoteHistoryCache.chunkSize =>
        current.updated(key, current.getOrElse(key, Nil) ++ events) :: done
      case (done, (key, events)) => Map(key -> events) :: done
    }.reverse

  /** Per key, the histories of `received` that are free of conflicts and that `validate` accepts; a history it
    * rejects is reported and discarded.
    */
  private def accepted(cache: RW, received: Map[K, Seq[InteractionEvent[F]]]): Map[K, History] =
    received.flatMap((key, events) => Try {
      val history = InteractionHistory(format, InteractionEvents(withoutConflicts(cache, key, events)))
      validate(history).get
      history
    }.fold(error => {
      syncLogger.logExceptionWarn(s"Discarded the history of $key received from $cache: it is malformed or the exercise rejects one of its answers", error)
      None
    }, history => Some(key -> history)))

  /** Merges a read into the local histories and what `cache` is known to hold; a listing read (`listed`: whether all
    * events were listed) also advances the destination's cursor and freshness. A read from a destination the state no
    * longer tracks changes nothing.
    */
  private def withFetched(current: CacheState[K, F, RW], cache: RW, received: Map[K, History], reported: Map[K, Seq[EventMetadata]],
      listed: Map[K, Boolean], cursors: Map[K, RemoteCursor], completed: Instant): CacheState[K, F, RW] =
    current.destinations.get(cache).fold(current) { tracked =>
      val keys = received.keySet ++ reported.keySet ++ listed.keySet
      val known = keys.foldLeft(tracked) { (values, key) =>
        val previous = values.getOrElse(key, DestinationKnowledge.empty)
        val metadata = received.get(key).fold(Nil)(_.metadata.values) ++ reported.getOrElse(key, Nil)
        values.updated(key, previous.copy(
          known = previous.known ++ metadata.map(event => event.eventId -> event),
          cursor = (previous.cursor.toList ++ cursors.get(key)).maxOption,
          lastRead = if listed.contains(key) then later(previous.lastRead, completed) else previous.lastRead,
          fullComparisonCompleted = if listed.get(key).contains(true) then later(previous.fullComparisonCompleted, completed)
          else previous.fullComparisonCompleted))
      }
      current.withLocalHistories(received).copy(destinations = current.destinations.updated(cache, known))
    }

  private def later(previous: Option[Instant], time: Instant): Option[Instant] = (previous.toList :+ time).maxOption

  // WRITING

  /** Merges `histories` into the local ones and writes what `cache` is missing of them. */
  def requestStore(cache: RW, histories: Map[K, History], forceFlush: Boolean = false): Future[Unit] = SyncPhases.attempt {
    mergeLocal(histories)
    send(cache, histories, forceFlush)
  }

  def requestStoreToAll(histories: Map[K, History], forceFlush: Boolean = false): Future[Unit] = SyncPhases.attempt {
    mergeLocal(histories)
    Future.traverse(destinations)(send(_, histories, forceFlush)).map(_ => ())
  }

  /** Writes what every destination is missing of the local histories. */
  def storeAll(forceFlush: Boolean = false): Future[Unit] = SyncPhases.attempt {
    val local = state.now().histories
    Future.traverse(destinations)(send(_, local, forceFlush)).map(_ => ())
  }

  /** Writes the strategy's selection of `histories` minus what `cache` is known to hold. A destination that keeps only
    * the selection ([[RemoteHistoryReaderWriter.keepsOnlySelection]], a local store) is also told to remove the events
    * it holds that the local history discarded or no longer selects; events never held locally are left alone.
    */
  private def send(cache: RW, histories: Map[K, History], forceFlush: Boolean): Future[Unit] = SyncPhases.attempt {
    require(strategies.contains(cache), "Cannot store to an unconfigured history destination")
    if forceFlush then flush(true)
    // Inputs belong to this request, even when the backing store defers its notification/update.
    val current = state.now().withLocalHistories(histories)

    def known(key: K): Set[EventId] = current.knownAt(cache, key).fold(Set.empty)(_.knownEventIds)

    val deltas = histories.keys.flatMap { key =>
      val delta = missing(current.histories(key), known(key), strategies(cache))
      Option.when(delta.events.values.nonEmpty)(key -> delta)
    }.toMap
    val removed = if !cache.keepsOnlySelection then Map.empty[K, Set[EventId]] else histories.keys.flatMap { key =>
      val local = current.histories(key)
      val selected = strategies(cache).selectEvents(local.events.values, local.stateOf).map(_.eventId)
      val held = local.events.ids ++ current.discarded.getOrElse(key, Set.empty)
      Some(known(key).intersect(held) -- selected).filter(_.nonEmpty).map(key -> _)
    }.toMap
    if deltas.isEmpty && removed.isEmpty then Future.unit else {
      val keys = deltas.keySet ++ removed.keySet
      val written = Try(cache.writer.writeAll(syncLogger, deltas, removed)).fold(Future.failed, identity)
      flushing(cache, cache.writer.flush(syncLogger, forceFlush))
      written.map { success =>
        if InteractionEntry.isMissing(success) then throw IllegalStateException(s"$cache acknowledged no write")
        state.update(_.withStored(cache, deltas.map((key, delta) => key -> delta.events.ids.toSeq.flatMap(current.histories(key).metadata.get)), success.elementsStored)
          .withRemoved(cache, removed.keySet, success.elementsRemoved).withWriteOutcome(cache, keys, None))
      }.andThen { case Failure(error) => state.update(_.withWriteOutcome(cache, keys, Some(WriteFailure.of(error, Instant.now())))) }
    }
  }.andThen { case Failure(error) => syncLogger.logExceptionWarn(s"Could not store event histories for ${histories.size} keys", error) }

  /** Flushes every destination; one that fails to flush is reported and does not keep the others from flushing. */
  def flush(forceFlush: Boolean = true): Unit = destinations.foreach { cache =>
    flushing(cache, cache.writer.flush(syncLogger, forceFlush))
    flushing(cache, cache.reader.flush(syncLogger, forceFlush))
  }
}

object RemoteHistoryCache {
  /** The events a read merges into the local histories at a time after the latest answers. */
  private val chunkSize = 200

  /** Where a cache keeps its state; updates are pure transitions and may be applied later than requested. */
  trait CacheStore[K, F <: InteractionFormat, RW] {
    def now(): CacheState[K, F, RW]

    def update(transition: CacheState[K, F, RW] => CacheState[K, F, RW]): Unit
  }

  object CacheStore {
    def apply[K, F <: InteractionFormat, RW](state: State[CacheState[K, F, RW]]): CacheStore[K, F, RW] = new CacheStore[K, F, RW] {
      def now(): CacheState[K, F, RW] = state.now()

      def update(transition: CacheState[K, F, RW] => CacheState[K, F, RW]): Unit = state.update(transition)
    }
  }

  /** A cache in its own state that holds every content it knows of. */
  def apply[K, F <: InteractionFormat, RW <: RemoteHistoryReaderWriter[K, F]](format: F, logger: SyncLogger,
      strategies: Seq[(RW, EventSyncStrategy)]): RemoteHistoryCache[K, F, RW] =
    new RemoteHistoryCache(format, logger, strategies, CacheStore(State(CacheState.empty(strategies.map(_._1).toSet))), holdingAll)

  /** Which contents of a key to release and to load, by the cache state and the events a destination still misses
    * ([[HistoryHolding.decide]]).
    */
  type Holding[K, F <: InteractionFormat, RW] = (K, CacheState[K, F, RW], Set[EventId]) => HistoryHolding.Decision

  /** Wants every content known and releases none. */
  def holdingAll[K, F <: InteractionFormat, RW]: Holding[K, F, RW] =
    (key, current, _) => HistoryHolding.Decision(Set.empty, current.metadataHistory(key).keySet)

  /** What one destination is known to hold for a key: the metadata of its events, where its reads stand, and the last
    * write of the key that failed (`failedWrite`) unless a later one succeeded. Only reads that list events advance
    * `cursor`, `lastRead` and (listing all of them) `fullComparisonCompleted`.
    */
  case class DestinationKnowledge(
      known: Map[EventId, EventMetadata],
      cursor: Option[RemoteCursor],
      lastRead: Option[Instant],
      fullComparisonCompleted: Option[Instant],
      failedWrite: Option[WriteFailure]) {
    def knownEventIds: Set[EventId] = known.keySet
  }

  object DestinationKnowledge {
    val empty: DestinationKnowledge = DestinationKnowledge(Map.empty, None, None, None, None)
  }

  /** An event's status at a destination, derived from the local history and what the destination is known to hold. */
  enum EventSyncStatus {
    /** Held locally and confirmed at the destination. */
    case Synced
    /** Held locally, not (yet) confirmed at the destination. */
    case LocalOnly
    /** Reported by the destination, its content not held locally. */
    case RemoteOnly
  }

  /** `discarded` names, per key, the events the local history dropped ([[InteractionHistory.cleanedHistory]] or a
    * replacing transition), which a refresh does not load again. `pending` holds, per key, a restoration whose answer is
    * not held yet ([[AnswerNavigation.PendingRestoration]]); it is recorded once a history holds that answer.
    */
  case class CacheState[K, F <: InteractionFormat, RW](
      histories: Map[K, InteractionHistory[F]],
      discarded: Map[K, Set[EventId]],
      destinations: Map[RW, Map[K, DestinationKnowledge]],
      pending: Map[K, AnswerNavigation.PendingRestoration] = Map.empty[K, AnswerNavigation.PendingRestoration]) {
    /** `history` replaces the one of `key`, cleaned among every event known of `key` ([[metadataHistory]]); the events
      * the cleanup drops count as discarded, whether held or only known. Events that are known but not held stay so.
      */
    def withHistory(key: K, history: InteractionHistory[F]): CacheState[K, F, RW] = {
      val restored = pending.get(key).flatMap(_.resolvedIn(history))
      val resolved = restored.fold(history)(history.addEvent)
      val unheld = reported(key) -- resolved.events.ids
      val (cleaned, obsolete) = resolved.cleanedAmong(unheld.values)
      val dropped = (histories.get(key).fold(Set.empty[EventId])(_.events.ids) ++ history.events.ids) -- cleaned.events.ids ++ obsolete
      copy(histories = histories.updated(key, cleaned),
        discarded = if dropped.isEmpty then discarded else discarded.updated(key, discarded.getOrElse(key, Set.empty) ++ dropped),
        pending = if restored.isEmpty then pending else pending - key)
    }

    /** `key`'s restoration that waits for its answer's content, replacing an earlier one. */
    def withPending(key: K, restoration: AnswerNavigation.PendingRestoration): CacheState[K, F, RW] =
      copy(pending = pending.updated(key, restoration))

    /** `key`'s history without the contents of `released`, which stay known ([[metadataHistory]]) and loadable: only
      * events a destination is known to hold can be released.
      */
    def withReleased(key: K, released: Set[EventId]): CacheState[K, F, RW] = histories.get(key).fold(this) { history =>
      val releasable = released.intersect(reported(key).keySet)
      if releasable.isEmpty then this else copy(histories = histories.updated(key, history.copy(events = history.events.selecting(event => !releasable(event.eventId)))))
    }

    /** What the destinations are known to hold of `key`, without discarded events; where several report an event, the
      * metadata that names its answer wins.
      */
    private def reported(key: K): Map[EventId, EventMetadata] = {
      val gone = discarded.getOrElse(key, Set.empty)
      destinations.values.flatMap(_.get(key)).flatMap(_.known.values).filterNot(event => gone(event.eventId)).foldLeft(Map.empty[EventId, EventMetadata]) {
        (all, event) => if all.get(event.eventId).exists(_.reference.nonEmpty) then all else all.updated(event.eventId, event)
      }
    }

    /** Every event known of `key` by its metadata: those held locally and those a destination is known to hold, except
      * discarded ones, and a pending restoration. The held ones' metadata names their answers
      * ([[InteractionHistory.metadata]]).
      */
    def metadataHistory(key: K): Map[EventId, EventMetadata] = {
      val known = reported(key) ++ histories.get(key).fold(Map.empty[EventId, EventMetadata])(_.metadata)
      pending.get(key).fold(known)(restoration =>
        known.updated(restoration.eventId, restoration.metadata(known.get(restoration.restoredFrom).flatMap(_.reference))))
    }

    def withLocalHistories(incoming: Map[K, InteractionHistory[F]]): CacheState[K, F, RW] =
      incoming.foldLeft(this) { case (merged, (key, history)) =>
        merged.withHistory(key, merged.histories.get(key).fold(history)(_.mergeWith(history)))
      }

    def knownAt(cache: RW, key: K): Option[DestinationKnowledge] = destinations.get(cache).flatMap(_.get(key))

    private def localIds(key: K): Set[EventId] = histories.get(key).fold(Set.empty)(_.events.ids)

    /** The status at `cache` of every event of `key` held locally or reported by `cache`, except discarded ones. */
    def statuses(cache: RW, key: K): Map[EventId, EventSyncStatus] = {
      val known = knownAt(cache, key).fold(Set.empty)(_.knownEventIds)
      localIds(key).map(id => id -> (if known(id) then EventSyncStatus.Synced else EventSyncStatus.LocalOnly)).toMap ++
        remoteOnly(cache, key).map(_ -> EventSyncStatus.RemoteOnly)
    }

    /** The events `cache` reports for `key` whose content is not held locally and was not discarded. */
    def remoteOnly(cache: RW, key: K): Set[EventId] =
      knownAt(cache, key).fold(Set.empty)(_.knownEventIds) -- localIds(key) -- discarded.getOrElse(key, Set.empty)

    /** Per key of `keys`, the latest answer and all its feedback events, which the cache holds in full. */
    def latestFullyKnown(keys: Set[K]): Map[K, Set[EventId]] =
      keys.flatMap(key => histories.get(key).map(history => key -> history.latestAnswerEvents.map(_.eventId))).toMap

    /** Tracked destinations known to hold the latest answer of `key` and all its feedback events. */
    def confirmedDestinations(key: K): Set[RW] = {
      val required = histories.get(key).fold(Set.empty[EventId])(_.latestAnswerEvents.map(_.eventId))
      destinations.keySet.filter(cache => required.subsetOf(knownAt(cache, key).fold(Set.empty)(_.knownEventIds)))
    }

    /** Per tracked destination, the last write of `key` to it that failed, unless a later one succeeded. */
    def failedWrites(key: K): Map[RW, WriteFailure] =
      destinations.flatMap((cache, known) => known.get(key).flatMap(_.failedWrite).map(cache -> _))

    /** Records how a write of `keys` to `cache` ended: `failure`, or success (`None`); an untracked destination is ignored. */
    def withWriteOutcome(cache: RW, keys: Set[K], failure: Option[WriteFailure]): CacheState[K, F, RW] =
      destinations.get(cache).fold(this)(tracked => copy(destinations = destinations.updated(cache, keys.foldLeft(tracked)((values, key) =>
        values.updated(key, values.getOrElse(key, DestinationKnowledge.empty).copy(failedWrite = failure))))))

    /** Tracks exactly `tracked`: knowledge of kept destinations stays, removed ones are forgotten, new ones start empty. */
    def trackingOnly(tracked: Set[RW]): CacheState[K, F, RW] =
      copy(destinations = tracked.map(cache => cache -> destinations.getOrElse(cache, Map.empty)).toMap)

    /** Registers the sent events that a committed write acknowledged as stored; an untracked destination is ignored. */
    def withStored(cache: RW, sent: Map[K, Iterable[EventMetadata]], stored: Set[EventId]): CacheState[K, F, RW] =
      destinations.get(cache).fold(this)(tracked => copy(destinations = destinations.updated(cache, sent.foldLeft(tracked) { case (values, (key, events)) =>
        val previous = values.getOrElse(key, DestinationKnowledge.empty)
        values.updated(key, previous.copy(known = previous.known ++ events.filter(event => stored(event.eventId)).map(event => event.eventId -> event)))
      })))

    /** Forgets, for `keys`, the events a committed write confirmed as removed from `cache`. */
    def withRemoved(cache: RW, keys: Set[K], removed: Set[EventId]): CacheState[K, F, RW] =
      if removed.isEmpty then this else destinations.get(cache).fold(this)(tracked => copy(destinations = destinations.updated(cache,
        keys.foldLeft(tracked)((values, key) => values.get(key).fold(values)(previous =>
          values.updated(key, previous.copy(known = previous.known -- removed)))))))
  }

  object CacheState {
    def empty[K, F <: InteractionFormat, RW](destinations: Set[RW]): CacheState[K, F, RW] =
      CacheState(Map.empty, Map.empty, destinations.map(_ -> Map.empty[K, DestinationKnowledge]).toMap)
  }

  case class CacheReportForKey[K, F <: InteractionFormat, RW](
      key: K,
      localHistory: InteractionHistory[F],
      lastKnownValues: Map[RW, DestinationKnowledge],
      pendingWrites: Map[RW, InteractionHistory[F]],
      syncedDestinations: Set[RW],
      statuses: Map[RW, Map[EventId, EventSyncStatus]])
}
