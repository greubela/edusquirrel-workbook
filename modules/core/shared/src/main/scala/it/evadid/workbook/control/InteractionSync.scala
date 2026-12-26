package it.evadid.workbook.control

import it.evadid.core.datastructures.state.State
import it.evadid.workbook.sync.remote.RemoteHistoryCache
import it.evadid.workbook.sync.remote.RemoteHistoryCache.{CacheState, CacheStore}
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.model.{InteractionEntry, InteractionInfo}
import it.evadid.workbook.history.HistoryHolding
import it.evadid.workbook.sync.{FormattedSyncDestination, SyncContext}

import java.time.{Duration, Instant}
import scala.concurrent.{ExecutionContext, Future}

/** Synchronization of the answers in `store` with the destinations of their connection, owned by an
  * [[InteractionController]] (its `sync`).
  *
  * Changed histories are stored when `schedule` runs the store, so changes made together share one write.
  * Phases keep the state they started with; the requests of one connection share its buffered destinations.
  *
  * Which contents stay in memory follows [[HistoryHolding]], by the exercises in view ([[showing]]): applied after
  * every read, and when `idle` runs after a change of the view or a store.
  */
final class InteractionSync private[control](store: State[InteractionInfo], schedule: (() => Unit) => Unit,
    idle: (() => Unit) => Unit) {
  private given ExecutionContext = ExecutionContext.global

  private type AnyInteraction = WorkbookInteractionElement[? <: InteractionFormat]

  private def info: InteractionInfo = store.now()

  // PENDING STORES

  /** Schedules a store of the changed history under `key` of the current session; requests until it runs join it. */
  private[control] def requestStore(key: String): Unit = {
    val pending = (info.session, key)
    val added = pendingStores.synchronized {
      val absent = !pendingStores.now().contains(pending)
      if absent then pendingStores.update(_ + pending)
      absent
    }
    if added then schedule(() => runPendingStores(Set(pending)))
  }

  private val pendingStores = State(Set.empty[(InteractionInfo.Session, String)])

  /** Runs pending stores of the current session once: when due or, earlier, before it is replaced or reconnected. */
  private def runPendingStores(only: Set[(InteractionInfo.Session, String)]): Unit = {
    val current = info
    val due = pendingStores.synchronized {
      val selected = pendingStores.now().intersect(only)
      pendingStores.update(_ -- selected)
      selected
    }
    if due.nonEmpty then {
      batch(current, due.filter(_._1 == current.session).map(_._2).toSeq, forceFlush = false)(storeEntry(_, state = current))
      idle(() => holdAll())
    }
  }

  /** Runs the pending stores at once and sends every buffered request of the current connection, e.g. before the
    * session is replaced or the page is closed.
    */
  def sendPending(): Unit = {
    runPendingStores(pendingStores.now())
    flush()
  }

  // HOLDING

  /** The keys of the exercises in view, e.g. those of the shown section. */
  private val view = State(Set.empty[String])

  /** Sets the exercises in view and applies the holding rule to every entry when `idle` runs. */
  def showing(keys: Set[String]): Unit = {
    view.set(keys)
    idle(() => holdAll())
  }

  /** Applies the holding rule to the entry under `key` at once, e.g. to load the answer a restoration waits for. */
  private[control] def holdNow(key: String): Future[Unit] = onEntry(key, info)(
    [F <: InteractionFormat] => (cache: EntryCache[F], entry: InteractionEntry[F]) => cache.hold(Set(entry.syncContext)))

  /** Loads every content of the entry under `key` ([[RemoteHistoryCache.loadAll]]); the holding rule releases them
    * again when `idle` runs.
    */
  def loadAll(key: String): Future[Unit] = onEntry(key, info)(
    [F <: InteractionFormat] => (cache: EntryCache[F], entry: InteractionEntry[F]) => cache.loadAll(Set(entry.syncContext)))
    .andThen(_ => idle(() => holdAll()))

  /** Loads every content of every entry, for readers of all answers (a downloaded or submitted session); completes,
    * also where a destination fails, once every entry was asked.
    */
  def loadEverything(): Future[Unit] = {
    val state = info
    batch(state, state.entries.keys.toSeq, forceFlush = false)(key => onEntry(key, state)(
      [F <: InteractionFormat] => (cache: EntryCache[F], entry: InteractionEntry[F]) => cache.loadAll(Set(entry.syncContext))))
      .recover { case _ => () }.andThen(_ => idle(() => holdAll()))
  }

  /** Applies the holding rule to every entry of the current state ([[RemoteHistoryCache.hold]]). */
  def holdAll(): Future[Unit] = {
    val state = info
    batch(state, state.entries.keys.toSeq, forceFlush = false)(key => onEntry(key, state)(
      [F <: InteractionFormat] => (cache: EntryCache[F], entry: InteractionEntry[F]) => cache.hold(Set(entry.syncContext))))
  }

  // SYNCHRONIZATION

  /** Writes the events each destination is missing; buffered destinations send them when flushed. */
  def store(interaction: AnyInteraction, forceFlush: Boolean = false): Future[Unit] = storeEntry(interaction.keyForSerialization, forceFlush)

  /** Asks every destination for its new events, for all of them once the last full comparison is five minutes old,
    * and loads the content of events held nowhere locally from the first destination holding them
    * ([[RemoteHistoryCache.refresh]]). A read failure is reported once the other destinations have been read.
    */
  def fetch(interaction: AnyInteraction, forceFlush: Boolean = false): Future[Unit] = fetchEntry(interaction.keyForSerialization, forceFlush)

  /** Stores the entry under `key` of `state` (by default the current one); a retired state's entry is sent with
    * its own connection, and its results reach only that state.
    */
  def storeEntry(key: String, forceFlush: Boolean = false, state: InteractionInfo = info): Future[Unit] =
    onEntry(key, state)([F <: InteractionFormat] => (cache: EntryCache[F], _: InteractionEntry[F]) => cache.storeAll(forceFlush))

  def fetchEntry(key: String, forceFlush: Boolean = false, state: InteractionInfo = info): Future[Unit] =
    onEntry(key, state)([F <: InteractionFormat] => (cache: EntryCache[F], entry: InteractionEntry[F]) =>
      cache.refresh(Set(entry.syncContext), Instant.now().minus(Duration.ofMinutes(5)), forceFlush))

  private def readLatestEntry(key: String, state: InteractionInfo): Future[Unit] =
    onEntry(key, state)([F <: InteractionFormat] => (cache: EntryCache[F], entry: InteractionEntry[F]) =>
      cache.readLatest(Set(entry.syncContext)))

  /** Sends the buffered requests of every destination of the current connection; a destination that fails to send
    * them is reported ([[it.evadid.workbook.sync.SyncConnection.flush]]).
    */
  def flush(): Unit = info.connection.flush()

  // PHASES

  def storeAll(forceFlush: Boolean = false): Future[Unit] = {
    val state = info
    batch(state, state.entries.keys.toSeq, forceFlush)(storeEntry(_, state = state))
  }

  def fetchAll(forceFlush: Boolean = false): Future[Unit] = {
    val state = info
    read(state, state.entries.keys.toSeq, forceFlush)
  }

  /** Reads, then writes, the state current at the start, even if another state is selected meanwhile. */
  def fetchAndStore(forceFlush: Boolean = false): Future[Unit] = {
    val state = info
    val keys = state.entries.keys.toSeq
    SyncPhases.inOrder(read(state, keys, forceFlush), batch(state, keys, forceFlush)(storeEntry(_, state = state)))
  }

  /** Reads and writes everything with forced flushes. */
  def ensureSynced(): Future[Unit] = fetchAndStore(forceFlush = true)

  /** Explicit synchronization of one interaction (e.g. its sync icon): writes and flushes its pending events, then
    * reads it back, since only events read from a destination count as synchronized.
    */
  def synchronize(interaction: AnyInteraction): Future[Unit] = {
    val state = info
    val keys = Seq(interaction.keyForSerialization).filter(_ => state.contains(interaction))
    SyncPhases.inOrder(batch(state, keys, forceFlush = true)(storeEntry(_, state = state)), read(state, keys, forceFlush = true))
  }

  /** Reads `keys` of `state` in two batches: first the latest answers of keys never read
    * ([[RemoteHistoryCache.readLatest]]), so that the page shows them at once, then the listing ([[fetchEntry]]).
    */
  private def read(state: InteractionInfo, keys: Seq[String], forceFlush: Boolean): Future[Unit] =
    SyncPhases.inOrder(batch(state, keys, forceFlush)(readLatestEntry(_, state)), batch(state, keys, forceFlush)(fetchEntry(_, state = state)))

  /** Runs `operation` for `keys` of `state`, then flushes if forced. Each entry registers its requests with the
    * shared buffers, so a forced phase sends one request per destination.
    */
  private def batch(state: InteractionInfo, keys: Seq[String], forceFlush: Boolean)(operation: String => Future[Unit]): Future[Unit] = {
    val operations = keys.map(key => SyncPhases.attempt(operation(key)))
    val flushing = if forceFlush then SyncPhases.attempt {
      state.connection.flush();
      Future.unit
    } else Future.unit
    SyncPhases.settled(operations :+ flushing)
  }

  private type EntryCache[F <: InteractionFormat] = RemoteHistoryCache[SyncContext, F, FormattedSyncDestination[F]]

  /** Runs `operation` on the cache of the entry under `key` in `state`. The cache reads the entry as the store holds
    * it while `state`'s session is current, and as `state` held it otherwise; its updates reach only that session,
    * and updates for destinations the session no longer uses are ignored.
    */
  private def onEntry(key: String, state: InteractionInfo)(
      operation: [F <: InteractionFormat] => (EntryCache[F], InteractionEntry[F]) => Future[Unit]): Future[Unit] =
    SyncPhases.attempt(state.entries.get(key).fold(Future.unit)(entry => operation(cacheOf(state, entry), entry)))

  private def cacheOf[F <: InteractionFormat](started: InteractionInfo, entry: InteractionEntry[F]): EntryCache[F] = {
    def inSession(current: InteractionInfo): Option[InteractionEntry[F]] =
      Option.when(current.session == started.session)(current.entryOption(entry.interaction)).flatten

    val cacheStore = new CacheStore[SyncContext, F, FormattedSyncDestination[F]] {
      def now(): CacheState[SyncContext, F, FormattedSyncDestination[F]] = inSession(info).getOrElse(entry).cache

      def update(transition: CacheState[SyncContext, F, FormattedSyncDestination[F]] => CacheState[SyncContext, F, FormattedSyncDestination[F]]): Unit =
        store.update(current => inSession(current).fold(current)(found => current.withEntry(found.copy(cache = transition(found.cache)))))
    }
    val strategies = entry.destinations(started.connection).map(destination => destination -> destination.information.syncInformation.strategy)
    val holding: RemoteHistoryCache.Holding[SyncContext, F, FormattedSyncDestination[F]] = (key, current, unconfirmed) =>
      current.histories.get(key).fold(HistoryHolding.Decision(Set.empty, Set.empty))(history =>
        HistoryHolding.decide(history, current.metadataHistory(key), unconfirmed, view.now()(entry.interaction.keyForSerialization)))
    new RemoteHistoryCache(entry.interaction.interactionFormat, started.connection.logger, strategies, cacheStore, holding,
      history => InteractionEntry.validate(entry.interaction, history.events.values))
  }
}
