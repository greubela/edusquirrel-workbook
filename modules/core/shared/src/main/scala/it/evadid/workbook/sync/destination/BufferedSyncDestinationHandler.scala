package it.evadid.workbook.sync.destination


import it.evadid.core.datastructures.state.State
import it.evadid.workbook.sync.destination.BufferedSyncDestinationHandler.*
import it.evadid.workbook.sync.remote.HistoryRequest
import it.evadid.workbook.sync.model.{HistoryInformation, InteractionHistoryJson}
import it.evadid.workbook.sync.{EventSyncStrategy, SyncContext, SyncSuccess, UsageContext}
import it.evadid.workbook.history.events.EventId
import it.evadid.core.util.logging.derived.SyncLogger

import java.time.Instant
import java.time.temporal.ChronoUnit
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.util.{Success, Try}

/** Collects the requests to `underlying` and sends them together: those of one flush as one read per strategy and one
  * write. `flushing` decides when a flush comes on its own ([[Flushing]]); a forced flush sends at once.
  */
case class BufferedSyncDestinationHandler(underlying: SyncDestinationHistoryHandler, flushing: Flushing = Flushing.AfterTimeOrCount)
  extends SyncDestinationHistoryHandler {
  override def syncLogger: SyncLogger = underlying.syncLogger

  override def definition: SyncDestinationDefinition = underlying.definition

  private val cachedStores = State(Vector.empty[CachedStoreRequest])
  private val cachedReads = State(Vector.empty[CachedReadRequest])
  // Batches are queued only here, where all requests are already registered and can be flushed together.
  private val lastFlush = State(Future.unit)
  private val flushScheduled = State(false)

  private given ExecutionContext = ExecutionContext.global

  /** Requests queued until the next flush are read together, once per strategy; each caller receives the part of the
    * answer that concerns its keys.
    */
  override def readHistoryInformation(request: HistoryRequest[SyncContext], strategy: EventSyncStrategy)
    (using ExecutionContext): Future[HistoryInformation] = synchronized {
    if request.keys.isEmpty then Future.successful(HistoryInformation.empty) else {
      val promise = Promise[HistoryInformation]()
      cachedReads.update(_ :+ CachedReadRequest(Instant.now(), request, strategy, promise))
      registered()
      promise.future
    }
  }

  /** Each caller receives the confirmations of its own events from the merged batch write. */
  override def storeHistories(values: Map[SyncContext, InteractionHistoryJson], removed: Map[SyncContext, Set[EventId]])
    (using ExecutionContext): Future[SyncSuccess[EventId]] = synchronized {
    if values.isEmpty && removed.values.forall(_.isEmpty) then Future.successful(SyncSuccess.emptyNow()) else
      Try(values.values.flatMap(_.eventIds).toSet ++ removed.values.flatten).fold(Future.failed, affected => {
        val promise = Promise[SyncSuccess[EventId]]()
        cachedStores.update(_ :+ CachedStoreRequest(Instant.now(), values, removed, affected, promise))
        registered()
        promise.future
      })
  }

  /** After a request was queued: flushes when due, or schedules one flush after the current task for all requests
    * queued until then.
    */
  private def registered(): Unit = flushing match {
    case Flushing.AfterTimeOrCount => flush(false)
    case Flushing.AfterTask(schedule) => if !flushScheduled.now() then {
      flushScheduled.set(true)
      schedule(() => {
        flushScheduled.set(false)
        flush(true)
      })
    }
  }

  def timestamps: Set[Instant] = synchronized {
    (cachedReads.now().map(_.requestTimestamp) ++ cachedStores.now().map(_.requestTimestamp)).toSet
  }

  private def shouldFlush: Boolean = timestamps.minOption.exists(time =>
    ChronoUnit.SECONDS.between(time, Instant.now()) >= 30) || cachedReads.now().size + cachedStores.now().size >= 30

  override def flush(forceFlush: Boolean = true): Unit = synchronized {
    if forceFlush || shouldFlush then {
      val stores = cachedStores.now()
      val reads = cachedReads.now()
      // Detach before calling the handler: callbacks may register another request.
      cachedStores.set(Vector.empty)
      cachedReads.set(Vector.empty)
      if stores.nonEmpty || reads.nonEmpty then {
        val batch = lastFlush.now().transformWith { _ =>
          handleStores(stores, underlying).flatMap(_ => handleReads(reads, underlying))
        }
        lastFlush.set(batch)
      } else underlying.flush(forceFlush)
    }
  }

  private def clear(operation: => Future[SyncSuccess[SyncContext]]): Future[SyncSuccess[SyncContext]] = synchronized {
    flush(true)
    val clearing = lastFlush.now().transformWith(_ => attempt(operation))
    lastFlush.set(clearing.map(_ => ()))
    clearing
  }

  override def clearAllHistories(context: UsageContext)(using ExecutionContext): Future[SyncSuccess[SyncContext]] = clear(underlying.clearAllHistories(context))

  override def clearValue(context: SyncContext)(implicit ec: ExecutionContext): Future[SyncSuccess[SyncContext]] = clear(underlying.clearValue(context))

  override def clearValues(context: UsageContext)(implicit ec: ExecutionContext): Future[SyncSuccess[SyncContext]] = clear(underlying.clearValues(context))
}

object BufferedSyncDestinationHandler {
  private given ExecutionContext = ExecutionContext.global

  private def attempt[A](run: => Future[A]): Future[A] = Try(run).fold(Future.failed, identity)

  // A delegate may buffer too. Register first, then flush; flushing before registration can leave callers waiting forever.
  private def execute[A](underlying: SyncDestinationHistoryHandler)(operation: => Future[A]): Future[A] = attempt {
    val pending = operation
    underlying.flush(true)
    pending
  }

  private def handleReads(reads: Seq[CachedReadRequest], underlying: SyncDestinationHistoryHandler): Future[Unit] =
    Future.traverse(reads.groupBy(_.strategy).toSeq) { (strategy, requests) =>
      val combined = HistoryRequest(requests.flatMap(_.request.queries),
        requests.flatMap(_.request.latestFullyKnown).groupMapReduce(_._1)(_._2)(_ ++ _))
      execute(underlying)(underlying.readHistoryInformation(combined, strategy)).transform { outcome =>
        requests.foreach(read => read.promise.tryComplete(outcome.map(_.restrictedTo(read.request.keys))))
        Success(())
      }
    }.map(_ => ())

  private def handleStores(stores: Seq[CachedStoreRequest], underlying: SyncDestinationHistoryHandler): Future[Unit] = {
    if stores.isEmpty then Future.unit else {
      // Merge queued deltas per key so that idempotent events are not lost when multiple
      // stores for the same key arrive before the buffer flushes; a later request's removal drops what an earlier one
      // sent, a later store what an earlier one removed. Deltas of a key that do not merge (events whose IDs name
      // different contents) are reported and left out; their callers' events stay unconfirmed.
      val storing = attempt {
        val (sent, removed) = stores.foldLeft((Map.empty[SyncContext, Vector[InteractionHistoryJson]], Map.empty[SyncContext, Set[EventId]])) {
          case ((sent, removed), request) =>
            val pruned = request.removed.foldLeft(sent)((acc, entry) => acc.get(entry._1).fold(acc)(histories =>
              acc.updated(entry._1, histories.map(_.only(id => !entry._2(id))))))
            val added = request.toStore.foldLeft(pruned)((acc, entry) => acc.updated(entry._1, acc.getOrElse(entry._1, Vector.empty) :+ entry._2))
            val stillRemoved = request.toStore.foldLeft(removed)((acc, entry) => acc.get(entry._1).fold(acc)(ids =>
              acc.updated(entry._1, ids -- entry._2.eventIds)))
            added -> request.removed.foldLeft(stillRemoved)((acc, entry) => acc.updated(entry._1, acc.getOrElse(entry._1, Set.empty) ++ entry._2))
        }
        val merged = sent.flatMap((key, histories) => Try(histories.reduce(_.merge(_))).fold(error => {
          underlying.syncLogger.logExceptionWarn(s"Left out the conflicting histories of ${key.keyForSerialisation} from a batched store", error)
          None
        }, history => Some(key -> history)))
        val toRemove = removed.filter(_._2.nonEmpty)
        if merged.isEmpty && toRemove.isEmpty then Future.successful(SyncSuccess.emptyNow[EventId]())
        else execute(underlying)(underlying.storeHistories(merged, toRemove))
      }
      storing.transform { outcome =>
        stores.foreach(request => request.promise.tryComplete(outcome.map(_.restrictedTo(request.affectedEvents))))
        Success(())
      }
    }
  }

  /** When queued requests are sent without a forced flush. */
  enum Flushing {
    /** Once the oldest is 30 s old or 30 are queued, e.g. for a server, so that typing sends no request per commit. */
    case AfterTimeOrCount

    /** In a task that `schedule` runs after the current one, together with all requests queued until then, e.g. for a
      * local store: a page that opens queues one request per exercise, and a change must not wait long, since only the
      * store's write protects it against closing the page.
      */
    case AfterTask(schedule: (() => Unit) => Unit)
  }

  private sealed trait CachedRequest {
    def requestTimestamp: Instant
  }

  private case class CachedStoreRequest(requestTimestamp: Instant, toStore: Map[SyncContext, InteractionHistoryJson],
      removed: Map[SyncContext, Set[EventId]], affectedEvents: Set[EventId], promise: Promise[SyncSuccess[EventId]])

  private case class CachedReadRequest(requestTimestamp: Instant, request: HistoryRequest[SyncContext], strategy: EventSyncStrategy,
      promise: Promise[HistoryInformation]) extends CachedRequest

}
