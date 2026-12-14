package it.evadid.core.datastructures.storage.remote


import it.evadid.core.datastructures.state.State
import it.evadid.core.datastructures.storage.remote.RemoteHistoryCache.*
import it.evadid.util.logging.derived.SyncLogger
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.sync.{EventSyncStrategy, SyncSuccess}
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.model.InteractionEntry
import it.evadid.workbook.history.events.{EventId, InteractionEvent, InteractionEvents}
import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success, Try}

/** Typed additive cache used by workbook synchronization.
  *
  * Each destination is tracked by the IDs of the immutable events it is known to hold. An event becomes known when a
  * read returns it or when a committed write acknowledges it ([[SyncSuccess.elementsStored]]); a requested write
  * alone is not evidence. A store sends the strategy's selection minus the known events; the buffered writer merges
  * repeated requests until it flushes. Lost or failed writes stay unconfirmed and are resent.
  *
  * Results for a destination that the state no longer tracks are ignored, so a replaced connection cannot change
  * its successor. A received history that `validate` rejects is reported and discarded.
  */
final class RemoteHistoryCache[K, F <: InteractionFormat, RW <: RemoteHistoryReaderWriter[K, F]](
    format: F, syncLogger: SyncLogger, cacheStrategies: Map[RW, EventSyncStrategy],
    state: CacheStore[K, F, RW], validate: InteractionHistory[F] => Try[Unit] = (_: InteractionHistory[F]) => Success(())) {
  private given ExecutionContext = ExecutionContext.global
  private type History = InteractionHistory[F]

  def histories: Map[K, History] = state.now().histories

  /** Per key: the local history, what each destination is known to hold, what it misses and whether it is confirmed. */
  def reports: Map[K, CacheReportForKey[K, F, RW]] = {
    val current = state.now()
    current.histories.map { (key, history) =>
      val known = current.destinations.flatMap((cache, values) => values.get(key).map(cache -> _))
      def knownIds(cache: RW): Set[EventId] = known.get(cache).fold(Set.empty)(_.knownEventIds)
      val pending = cacheStrategies.map((cache, strategy) => cache -> missing(history, knownIds(cache), strategy))
      key -> CacheReportForKey(key, history, known, pending, current.confirmedDestinations(key).intersect(cacheStrategies.keySet))
    }
  }

  private def attempt[A](operation: => Future[A]): Future[A] = Try(operation).fold(Future.failed, identity)
  private def empty: History = InteractionHistory(format, InteractionEvents.empty)
  private def later(a: Option[Instant], b: Option[Instant]): Option[Instant] = (a.toList ++ b).maxOption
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

  /** Freshness is measured by successful tail-read completion, independently of event timestamps and write acknowledgements. */
  def ensureMaxAge(keys: Set[K], maximumAcceptableAge: Instant = Instant.now(),
      forceFlush: Boolean = false): Future[Unit] = attempt {
    if forceFlush then flush(true)
    val current = state.now()
    val requests = cacheStrategies.keys.toList.flatMap { cache =>
      val outdated = keys.filter(key => current.knownAt(cache, key)
        .flatMap(_.fetchCompleted).forall(_.isBefore(maximumAcceptableAge)))
      outdated.groupBy(key => current.knownAt(cache, key).flatMap(_.fetchedThrough))
        .toList.map((cursor, selected) => (cache, selected, cursor))
    }
    Future.traverse(requests)((cache, selected, cursor) =>
      fetch(cache, selected, cursor, Instant.MAX, forceFlush, trackProgress = true)).map(_ => ())
  }

  /** Query explicit windows without claiming the unread portions of a history have been refreshed. */
  def fetchEventsBetween(keys: Seq[K], starting: Instant, until: Instant,
      forceFlush: Boolean = false): Future[Map[K, Seq[InteractionEvent[F]]]] = attempt {
    require(!until.isBefore(starting), "History range end must not precede its start")
    if forceFlush then flush(true)
    Future.traverse(cacheStrategies.keys)(cache =>
      fetch(cache, keys.toSet, Some(starting), until, forceFlush, trackProgress = false)).map(combine)
  }

  /** A successful destination can restore its events independently of unavailable peers. */
  def fetchAllFrom(destination: RW, keys: Set[K], forceFlush: Boolean = false): Future[Map[K, Seq[InteractionEvent[F]]]] = attempt {
    require(cacheStrategies.contains(destination), "Cannot read an unconfigured history destination")
    fetch(destination, keys, None, Instant.MAX, forceFlush, trackProgress = true)
      .map(response => combine(List(response)))
  }

  /** Normal polls replay the last event; periodic full reads also recover late uploads with older timestamps. */
  def refreshFrom(destination: RW, keys: Set[K], fullRefreshBefore: Instant,
      forceFlush: Boolean = false): Future[Map[K, Seq[InteractionEvent[F]]]] = attempt {
    require(cacheStrategies.contains(destination), "Cannot read an unconfigured history destination")
    val current = state.now()
    val windows = keys.groupBy { key =>
      current.knownAt(destination, key).filter(_.fullFetchCompleted.exists(time => !time.isBefore(fullRefreshBefore)))
        .flatMap(value => value.fetchedThrough.orElse(value.fetchCompleted))
    }
    Future.traverse(windows.toSeq) { (cursor, selected) =>
      fetch(destination, selected, cursor, Instant.MAX, forceFlush, trackProgress = true)
    }.map(combine)
  }

  def fetchAll(keys: Set[K], forceFlush: Boolean = false): Future[Map[K, Seq[InteractionEvent[F]]]] = attempt {
    if forceFlush then flush(true)
    Future.traverse(cacheStrategies.keys)(cache =>
      fetch(cache, keys, None, Instant.MAX, forceFlush, trackProgress = true)).map(combine)
  }

  private def combine(responses: Iterable[Map[K, History]]): Map[K, Seq[InteractionEvent[F]]] =
    responses.flatMap(_.toList).groupMapReduce(_._1)(_._2)(_.mergeWith(_))
      .map((key, history) => key -> history.events.values.toList.sortBy(_.timestamp))

  private def fetch(cache: RW, keys: Set[K], starting: Option[Instant], until: Instant,
      forceFlush: Boolean, trackProgress: Boolean): Future[Map[K, History]] = attempt {
    if keys.isEmpty then Future.successful(Map.empty) else {
      val strategy = cacheStrategies(cache)
      val pending = starting match {
        case None => cache.reader.fetchAll(syncLogger, keys, strategy)
        case Some(from) => cache.reader.fetchEventsBetween(syncLogger, keys.toSeq, from, until, strategy)
      }
      flushing(cache, cache.reader.flush(syncLogger, forceFlush))
      pending.map { response =>
        if InteractionEntry.isMissing(response) then throw IllegalStateException(s"$cache answered no histories")
        val completed = Instant.now()
        // Each key is read on its own: a malformed history (e.g. a missing event) is discarded without hiding the others.
        val received = keys.flatMap { key =>
          Try {
            val events = complete(cache, key, Some(response.getOrElse(key, Nil)).filterNot(InteractionEntry.isMissing).getOrElse(Nil))
            val bounded = events.filter(event =>
              starting.forall(from => !event.timestamp.isBefore(from)) && !event.timestamp.isAfter(until))
            val history = InteractionHistory(format, InteractionEvents(withoutConflicts(cache, key, bounded)))
            validate(history).get
            key -> history
          }.fold(error => {
            syncLogger.logExceptionWarn(s"Discarded the history of $key received from $cache: it is malformed or the exercise rejects one of its answers", error)
            None
          }, Some(_))
        }.toMap
        state.update(withFetched(_, cache, received, completed, trackProgress, fullRead = starting.isEmpty))
        received
      }
    }
  }.andThen { case Failure(error) => syncLogger.logExceptionWarn(s"Could not fetch event histories for ${keys.size} keys", error) }

  /** Merges a read into the local and destination histories; only tracked reads advance the destination's progress.
    * A read from a destination the state no longer tracks changes nothing.
    */
  private def withFetched(current: CacheState[K, F, RW], cache: RW, received: Map[K, History], completed: Instant,
      trackProgress: Boolean, fullRead: Boolean): CacheState[K, F, RW] = current.destinations.get(cache).fold(current) { tracked =>
    val remote = received.foldLeft(tracked) { case (values, (key, history)) =>
      val previous = values.getOrElse(key, RemoteHistoryValue.empty)
      values.updated(key, previous.copy(
        knownEventIds = previous.knownEventIds ++ history.events.ids,
        fullFetchCompleted = if trackProgress && fullRead then later(previous.fullFetchCompleted, Some(completed)) else previous.fullFetchCompleted,
        fetchCompleted = if trackProgress then later(previous.fetchCompleted, Some(completed)) else previous.fetchCompleted,
        fetchedThrough = if trackProgress then later(previous.fetchedThrough, history.events.timestampLastChanged) else previous.fetchedThrough))
    }
    val histories = received.foldLeft(current.histories) { case (histories, (key, history)) =>
      histories.updated(key, histories.getOrElse(key, empty).mergeWith(history).cleanedHistory())
    }
    current.copy(histories = histories, destinations = current.destinations.updated(cache, remote))
  }

  /** Merges `histories` into the local ones and writes what `cache` is missing of them. */
  def requestStore(cache: RW, histories: Map[K, History], forceFlush: Boolean = false): Future[Unit] = attempt {
    mergeLocal(histories)
    send(cache, histories, forceFlush)
  }

  def requestStoreToAll(histories: Map[K, History], forceFlush: Boolean = false): Future[Unit] = attempt {
    mergeLocal(histories)
    Future.traverse(cacheStrategies.keys)(send(_, histories, forceFlush)).map(_ => ())
  }

  /** Writes what every destination is missing of the local histories. */
  def storeAll(forceFlush: Boolean = false): Future[Unit] = attempt {
    val local = state.now().histories
    Future.traverse(cacheStrategies.keys)(send(_, local, forceFlush)).map(_ => ())
  }

  /** Writes the strategy's selection of `histories` minus what `cache` is known to hold. */
  private def send(cache: RW, histories: Map[K, History], forceFlush: Boolean): Future[Unit] = attempt {
    require(cacheStrategies.contains(cache), "Cannot store to an unconfigured history destination")
    if forceFlush then flush(true)
    // Inputs belong to this request, even when the backing store defers its notification/update.
    val current = state.now().withLocalHistories(histories)
    val deltas = histories.keys.flatMap { key =>
      val known = current.knownAt(cache, key).fold(Set.empty)(_.knownEventIds)
      val delta = missing(current.histories(key), known, cacheStrategies(cache))
      Option.when(delta.events.values.nonEmpty)(key -> delta)
    }.toMap
    if deltas.isEmpty then Future.unit else {
      val written = cache.writer.writeAll(syncLogger, deltas)
      flushing(cache, cache.writer.flush(syncLogger, forceFlush))
      written.map { success =>
        if InteractionEntry.isMissing(success) then throw IllegalStateException(s"$cache acknowledged no write")
        state.update(_.withStored(cache, deltas.map((key, delta) => key -> delta.events.ids), success.elementsStored))
      }
    }
  }.andThen { case Failure(error) => syncLogger.logExceptionWarn(s"Could not store event histories for ${histories.size} keys", error) }

  /** Flushes every destination; one that fails to flush is reported and does not keep the others from flushing. */
  def flush(forceFlush: Boolean = true): Unit = cacheStrategies.keys.foreach { cache =>
    flushing(cache, cache.writer.flush(syncLogger, forceFlush))
    flushing(cache, cache.reader.flush(syncLogger, forceFlush))
  }
}

object RemoteHistoryCache {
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

  def apply[K, F <: InteractionFormat, RW <: RemoteHistoryReaderWriter[K, F]](
      format: F, logger: SyncLogger, strategies: Map[RW, EventSyncStrategy]): RemoteHistoryCache[K, F, RW] =
    new RemoteHistoryCache(format, logger, strategies, CacheStore(State(CacheState.empty(strategies.keySet))))

  /** What one destination is known to hold for a key; the progress fields advance only with tracked reads. */
  case class RemoteHistoryValue(
      knownEventIds: Set[EventId],
      fetchCompleted: Option[Instant],
      fetchedThrough: Option[Instant],
      fullFetchCompleted: Option[Instant])

  object RemoteHistoryValue {
    val empty: RemoteHistoryValue = RemoteHistoryValue(Set.empty, None, None, None)
  }

  case class CacheState[K, F <: InteractionFormat, RW](
      histories: Map[K, InteractionHistory[F]],
      destinations: Map[RW, Map[K, RemoteHistoryValue]]) {
    def withLocalHistories(incoming: Map[K, InteractionHistory[F]]): CacheState[K, F, RW] =
      copy(histories = incoming.foldLeft(histories) { case (merged, (key, history)) =>
        merged.updated(key, merged.get(key).fold(history)(_.mergeWith(history)).cleanedHistory())
      })

    def knownAt(cache: RW, key: K): Option[RemoteHistoryValue] = destinations.get(cache).flatMap(_.get(key))

    /** Tracked destinations known to hold the latest answer of `key` and all its feedback events. */
    def confirmedDestinations(key: K): Set[RW] = {
      val required = histories.get(key).fold(Set.empty[EventId])(_.latestAnswerEvents.map(_.eventId))
      destinations.keySet.filter(cache => required.subsetOf(knownAt(cache, key).fold(Set.empty)(_.knownEventIds)))
    }

    /** Tracks exactly `tracked`: knowledge of kept destinations stays, removed ones are forgotten, new ones start empty. */
    def trackingOnly(tracked: Set[RW]): CacheState[K, F, RW] =
      copy(destinations = tracked.map(cache => cache -> destinations.getOrElse(cache, Map.empty)).toMap)

    /** Registers the sent events that a committed write acknowledged as stored; an untracked destination is ignored. */
    def withStored(cache: RW, sent: Map[K, Set[EventId]], stored: Set[EventId]): CacheState[K, F, RW] =
      destinations.get(cache).fold(this)(tracked => copy(destinations = destinations.updated(cache, sent.foldLeft(tracked) { case (values, (key, ids)) =>
        val previous = values.getOrElse(key, RemoteHistoryValue.empty)
        values.updated(key, previous.copy(knownEventIds = previous.knownEventIds ++ ids.intersect(stored)))
      })))
  }

  object CacheState {
    def empty[K, F <: InteractionFormat, RW](destinations: Set[RW]): CacheState[K, F, RW] =
      CacheState(Map.empty, destinations.map(_ -> Map.empty[K, RemoteHistoryValue]).toMap)
  }

  case class CacheReportForKey[K, F <: InteractionFormat, RW](
      key: K,
      localHistory: InteractionHistory[F],
      lastKnownValues: Map[RW, RemoteHistoryValue],
      pendingWrites: Map[RW, InteractionHistory[F]],
      syncedDestinations: Set[RW])
}
