package it.evadid.core.datastructures.storage


import it.evadid.core.datastructures.storage.EvaDataCacheBase.*
import it.evadid.core.datastructures.storage.CacheElementStatus.*
import it.evadid.core.util.error.SerializedException
import it.evadid.core.util.logging.{Logger, LoggingLevel}

import java.time.Instant
import scala.collection.mutable
import scala.concurrent.*
import scala.util.{Failure, Success, Try}

/** The shared cache of outputs per input, computed by `function`: concurrent requests share one load, failures are
  * retried on the next request (`retryFailedOnNextFetch`). It is
  * either an [[EvaDataCache]] or an [[EvaDataCacheWithContext]], whose loads may give its function the request's
  * context.
  * A `capacity` bounds the entries for unbounded inputs (such as program drafts): beyond it, the oldest entries that
  * are not loading are evicted. Outputs known without loading are registered with [[informAboutResult]];
  * [[tryLoadingSync]] answers at once where the function is synchronous. `logging` decides how inputs and outputs
  * appear in log messages.
  */
abstract class EvaDataCacheBase[I, O] private[storage](
    val baseLogger: Logger,
    function: CacheFunction[I, O],
    logging: CacheLoggingConfig[I, O] = CacheLoggingConfig[I, O](),
    val retryFailedOnNextFetch: Boolean = true,
    val capacity: Option[Int] = None
) {

  assert(baseLogger != null, "base logger must not be null!")
  assert(capacity.forall(_ > 0), "capacity must be positive")
  // The cache summary accompanies warnings and errors; frequent info messages stay short.
  private[storage] lazy val cacheLogger: Logger = Logger.deriveFrom(baseLogger, (msg, level) =>
    if level == LoggingLevel.INFO then msg else appendCacheInfoToMsg(msg))

  // actual cache, in the order inputs were first requested

  private[storage] val cachedRequests: mutable.LinkedHashMap[I, CachedRequest[I, O]] = mutable.LinkedHashMap.empty

  lazy val syncLock: EvaDataCacheBase[I, O] = this

  private[storage] var cache_hits: Long = 0
  private[storage] var cache_misses: Long = 0

  def statusSnapshot: Map[I, CacheElementStatus] = syncLock.synchronized {
    cachedRequests.iterator.map((input, request) => input -> request.associatedStatus).toMap
  }

  private def ensureCache(input: I, forceReloading: CachedRequest[I, O] => Boolean = _ => false): CachedRequest[I, O] = syncLock.synchronized {
    cachedRequests.get(input) match {
      case None =>
        cache_misses += 1
        startExecution(input)
      case Some(request) if forceReloading(request) || request.isInstanceOf[DeletedRequest[?, ?]] =>
        cacheLogger.logInfo(s"Forced reloading of input ${formatInputForLogging(input)} (element in cache: $request)")
        startExecution(input)
      case Some(request) =>
        cacheLogger.logInfo(s"Cache hit for ${formatInputForLogging(input)} with age of element: ${request.requestCompletedAt}")
        cache_hits += 1
        request
    }
  }

  private[storage] def startExecution(input: I): CachedRequest[I, O] = syncLock.synchronized {
    cacheLogger.logInfo("requested execution for " + formatInputForLogging(input))
    registerRequest(input)(function.executeAsync(input)(using ExecutionContext.global))
  }

  private def registerRequest(input: I)(loading: => Future[O]): CachedRequest[I, O] = {
    val request = StartedRequest(this, input)
    // Install before invoking the loader, which may synchronously reenter the cache.
    cachedRequests.put(input, request)
    evictBeyondCapacity(input)
    completeRequest(request, Try(loading).fold(Future.failed, identity))
    request
  }

  /** Evicts the oldest entries beyond `capacity`, except loading ones (whose waiters expect them) and `kept`. */
  private[storage] def evictBeyondCapacity(kept: I): Unit = capacity.foreach { limit =>
    val evicted = cachedRequests.iterator
      .collect { case (input, request) if input != kept && !request.isInstanceOf[StartedRequest[?, ?]] => input }
      .take(cachedRequests.size - limit).toList
    evicted.foreach(cachedRequests.remove)
  }

  private def completeRequest(request: StartedRequest[I, O], outFuture: Future[O]): Unit = {
    outFuture.onComplete {
      case Success(outputData) => request.succeeded(outputData)
      case Failure(error) => request.failed(request.input, error)
    }(using ExecutionContext.global)
  }

  // public api

  /** The output of `input` without waiting: a cached output, or, if the function is synchronous, the output computed
    * now on the caller's thread (outside the lock, so other threads are not blocked meanwhile; rarely, two threads
    * compute the same input). An asynchronous function starts loading (on `asyncFallbackEc`) and this attempt fails
    * with [[EvaDataCacheBase.NotAvailableSynchronously]], as it does while a load is running.
    */
  def tryLoadingSync(input: I)(implicit asyncFallbackEc: ExecutionContext): Try[O] = {
    val known: Option[Try[O]] = syncLock.synchronized {
      cachedRequests.get(input) match {
        case Some(finished: SucceededRequest[I, O]) =>
          cache_hits += 1
          Some(Success(finished.output))
        case Some(_: StartedRequest[I, O]) => Some(Failure(NotAvailableSynchronously(formatInputForLogging(input))))
        case Some(failed: FailedRequest[I, O]) if !retryFailedOnNextFetch => Some(Failure(failed.cause))
        case _ => None
      }
    }
    known.getOrElse(function match {
      case sync: SyncCacheFunction[I, O] =>
        syncLock.synchronized(cache_misses += 1)
        val computed = Try(sync.executeSync(input))
        computed.fold(informAboutFailure(input, _), informAboutResult(input, _))
        computed
      case _: AsyncCacheFunction[I, O] =>
        loadAsFuture(input)
        Failure(NotAvailableSynchronously(formatInputForLogging(input)))
    })
  }

  /** Registers an output known without loading (computed synchronously by the caller), completing any load of it. */
  def informAboutResult(input: I, output: O): Unit = syncLock.synchronized {
    cachedRequests.get(input) match {
      case Some(started: StartedRequest[I, O]) => started.succeeded(output)
      case _ =>
        cachedRequests.put(input, SucceededRequest(this, output))
        evictBeyondCapacity(input)
    }
  }

  /** Registers a failure known without loading, completing any load of it. */
  private def informAboutFailure(input: I, cause: Throwable): Unit = syncLock.synchronized {
    cachedRequests.get(input) match {
      case Some(started: StartedRequest[I, O]) => started.failed(input, cause)
      case _ =>
        cachedRequests.put(input, FailedRequest(this, input, cause))
        evictBeyondCapacity(input)
        cacheLogger.logExceptionWarn(s"Computing failed for input '${formatInputForLogging(input)}'", cause)
    }
  }

  def removeFromCache(toDelete: Seq[I] = List()): Unit = syncLock.synchronized {
    toDelete.foreach(curInput =>
      if cachedRequests.contains(curInput) then cachedRequests.put(curInput, DeletedRequest(this, curInput)))
  }

  def cacheCopy(): Map[I, O] = syncLock.synchronized {
    cachedRequests.iterator.flatMap((input, request) => request.outputIfPresent.map(input -> _)).toMap
  }

  def loadAsFuture(input: I, maximumAge: Instant)(implicit ec: ExecutionContext): Future[O] = syncLock.synchronized {
    ensureCache(input, (cache: CachedRequest[I, O]) => cache.requestCompletedAt.forall(_.isBefore(maximumAge))).createFuture
  }

  def loadAsFuture(input: I, forceReloading: Boolean = false)(implicit ec: ExecutionContext): Future[O] = syncLock.synchronized {
    ensureCache(input, _ => forceReloading).createFuture
  }

  // logging

  private[storage] def formatInputForLogging(in: I): String = logging.formatInput(in)

  private def formatOutputForLogging(out: O): String = logging.formatOutput(out)

  override def toString: String = syncLock.synchronized {
    appendCacheInfoToMsg("EvaDataCache")
  }

  private def appendCacheInfoToMsg(msg: String): String = syncLock.synchronized {
    val cached: Seq[CachedRequest[I, O]] = cachedRequests.toList.map(_._2)
    val succeeded: Seq[SucceededRequest[I, O]] = cached.collect { case finished: SucceededRequest[I, O] => finished }
    val failed: Seq[FailedRequest[I, O]] = cached.collect { case finished: FailedRequest[I, O] => finished }
    val deleted: Seq[DeletedRequest[I, O]] = cached.collect { case deleted: DeletedRequest[I, O] => deleted }
    val started: Seq[StartedRequest[I, O]] = cached.collect { case started: StartedRequest[I, O] => started }

    val cacheInfoLines: Seq[String] = List(
      s"cache status: currently ${cachedRequests.size} elements (${started.size} loading + ${succeeded.size} finished + ${failed.size} failed + ${deleted.size} deleted)",
      Logger.formatPerformance("cache", cache_hits, cache_hits + cache_misses, "cache hits", "total requests"),
      Logger.formatPerformance("fetching", succeeded.size, succeeded.size + failed.size, "succeeded elements", "succeeded + failed elements")
    )
    cacheInfoLines.mkString(msg + "\n    Cache Info:\n        ", "\n        ", "\n")
  }


}

/** The cache of outputs per input whose function needs no context. */
final class EvaDataCache[I, O](
    baseLogger: Logger,
    function: CacheFunction[I, O],
    logging: CacheLoggingConfig[I, O] = CacheLoggingConfig[I, O](),
    retryFailedOnNextFetch: Boolean = true,
    capacity: Option[Int] = None
) extends EvaDataCacheBase[I, O](baseLogger, function, logging, retryFailedOnNextFetch, capacity)

object EvaDataCacheBase {

  /** The output is not available without waiting: it is loading, or its function is asynchronous. */
  final class NotAvailableSynchronously(input: String)
    extends Exception(s"The output for '$input' is not available synchronously; it is loading.")


  private[storage] trait CachedRequest[I, O] {

    val associatedStore: EvaDataCacheBase[I, O]

    val outputIfPresent: Option[O]

    def createFuture: Future[O]

    def requestCompletedAt: Option[Instant] = None

    def associatedStatus: CacheElementStatus

  }

  private[storage] case class SucceededRequest[I, O](associatedStore: EvaDataCacheBase[I, O], output: O, timestamp: Instant = Instant.now()) extends CachedRequest[I, O] {

    override val outputIfPresent: Option[O] = Some(output)

    def createFuture: Future[O] = Future.successful(output)

    override def requestCompletedAt: Option[Instant] = Some(timestamp)

    override def associatedStatus: CacheElementStatus = PRESENT()
  }

  private[storage] case class FailedRequest[I, O](associatedStore: EvaDataCacheBase[I, O], input: I, cause: Throwable, timestamp: Instant = Instant.now()) extends CachedRequest[I, O] {

    override val outputIfPresent: Option[O] = None

    def createFuture: Future[O] = {
      if (!associatedStore.retryFailedOnNextFetch) Future.failed(cause)
      else associatedStore.startExecution(input).createFuture
    }

    override def requestCompletedAt: Option[Instant] = Some(timestamp)

    override def associatedStatus: CacheElementStatus = FAILED(SerializedException(cause))
  }

  private[storage] case class DeletedRequest[I, O](associatedStore: EvaDataCacheBase[I, O], input: I) extends CachedRequest[I, O] {

    override val outputIfPresent: Option[O] = None

    def createFuture: Future[O] = associatedStore.startExecution(input).createFuture

    override def associatedStatus: CacheElementStatus = DELETED()
  }

  private[storage] case class StartedRequest[I, O](associatedStore: EvaDataCacheBase[I, O], input: I) extends CachedRequest[I, O] {

    override val outputIfPresent: Option[O] = None

    private val completion = Promise[O]()

    def createFuture: Future[O] = completion.future

    private def stillCurrent: Boolean = associatedStore.cachedRequests.get(input).forall(_ eq this)

    /** Installs the completed request unless a newer request replaced this one; returns whether it was installed. */
    private def replaceIfCurrent(key: I, completed: => CachedRequest[I, O]): Boolean = associatedStore.syncLock.synchronized {
      if !stillCurrent then false
      else {
        associatedStore.cachedRequests.put(key, completed)
        true
      }
    }

    def succeeded(output: O): Unit = {
      if replaceIfCurrent(input, SucceededRequest(associatedStore, output)) then
        associatedStore.cacheLogger.logInfo(s"Successfully calculated output: '${associatedStore.formatInputForLogging(input)}' -> '${associatedStore.formatOutputForLogging(output)}'")
      completion.trySuccess(output)
    }

    def failed(input: I, cause: Throwable): Unit = {
      if replaceIfCurrent(input, FailedRequest(associatedStore, input, cause)) then
        associatedStore.cacheLogger.logExceptionWarn(s"Ignoring since fetching failed for input '${associatedStore.formatInputForLogging(input)}'", cause)
      completion.tryFailure(cause)
    }

    /** Fails the callers but keeps `previous` as the output ([[EvaDataCacheWithContext.loadWithContext]]). */
    def failedKeeping(previous: O, cause: Throwable): Unit = {
      if replaceIfCurrent(input, SucceededRequest(associatedStore, previous)) then
        associatedStore.cacheLogger.logExceptionWarn(s"Kept the earlier output since loading failed for input '${associatedStore.formatInputForLogging(input)}'", cause)
      completion.tryFailure(cause)
    }

    override def associatedStatus: CacheElementStatus = STARTED()
  }
}
