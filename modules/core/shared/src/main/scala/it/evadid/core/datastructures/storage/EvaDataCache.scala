package it.evadid.core.datastructures.storage


import it.evadid.core.datastructures.state.State
import it.evadid.core.datastructures.state.async.AsyncDataState.*
import it.evadid.core.datastructures.state.async.{AsyncData, AsyncDataState, AsyncState}
import it.evadid.core.datastructures.storage.EvaDataCacheBase.*
import it.evadid.core.datastructures.storage.CacheElementStatus.*
import it.evadid.core.util.io.Serializer
import it.evadid.distribution.command.SerializedException
import it.evadid.util.logging.Logger
import upickle.default.*

import java.time.Instant
import scala.collection.mutable
import scala.concurrent.*
import scala.util.{Failure, Success, Try}

/** The shared cache of outputs per input, computed by `function`: concurrent requests share one load, failures are
  * retried on the next request (`retryFailedOnNextFetch`) and each entry is observable as an [[AsyncData]]. It is
  * either an [[EvaDataCache]], whose function needs no context, or an [[EvaDataCacheWithContext]], whose loads may give
  * `function` the request's context; the output is cached per input whatever its context.
  * A `capacity` bounds the entries for unbounded inputs (such as program drafts): beyond it, the oldest entries that
  * are not loading are evicted. Outputs known without loading are registered with [[informAboutResult]];
  * [[tryLoadingSync]] answers at once where the function is synchronous. `logging` decides how inputs and outputs
  * appear in log messages.
  */
sealed abstract class EvaDataCacheBase[I, C, O](
    val baseLogger: Logger,
    function: CacheFunction[I, C, O],
    logging: CacheLoggingConfig[I, O] = CacheLoggingConfig[I, O](),
    val retryFailedOnNextFetch: Boolean = true,
    val capacity: Option[Int] = None
) {

  assert(baseLogger != null, "base logger must not be null!")
  assert(capacity.forall(_ > 0), "capacity must be positive")
  // The cache summary accompanies warnings and errors; frequent info messages stay short.
  private lazy val cacheLogger: Logger = Logger.deriveFrom(baseLogger, (msg, level) =>
    if level == it.evadid.util.logging.LoggingLevel.INFO then msg else appendCacheInfoToMsg(msg))

  // actual cache, in the order inputs were first requested

  private val cachedRequests: mutable.LinkedHashMap[I, CachedRequest[I, O]] = mutable.LinkedHashMap.empty

  lazy val syncLock: EvaDataCacheBase[I, C, O] = this

  private var cache_hits: Long = 0
  private var cache_misses: Long = 0

  private def emptyAsyncState: State[AsyncDataState[Nothing, O]] = syncLock.synchronized {
    State(AsyncDataLoading[Nothing, O]())
  }

  def statusSnapshot: Map[I, CacheElementStatus] = syncLock.synchronized {
    cachedRequests.iterator.map((input, request) => input -> request.associatedStatus).toMap
  }

  def getCurrentElementStatus(input: I, loadIfNotPresent: Boolean = false): CacheElementStatus = syncLock.synchronized {
    cachedRequests.get(input).map(_.associatedStatus).getOrElse(UNKNOWN())
  }

  def getSyncIfInCache(input: I, loadIfNotPresent: Boolean): Option[O] = syncLock.synchronized {
    val res: Option[O] = cachedRequests.get(input).match {
      case Some(finished: SucceededRequest[I, O]) => Some(finished.output)
      case _ => None
    }
    if (res.isEmpty && loadIfNotPresent) ensureCache(input)
    res
  }

  def informAboutExistingFuture(input: I, outFuture: Future[O], replaceIfExist: Boolean = false): Unit = syncLock.synchronized {
    cacheLogger.logInfo("informed about existence of future for " + formatInputForLogging(input))

    def startRequest(asyncState: State[AsyncDataState[Nothing, O]]): Unit = {
      cacheLogger.logInfo("future is registered to deliver result (input: " + formatInputForLogging(input) + ")")
      registerRequest(input, asyncState)(outFuture)
    }

    getCurrentElementStatus(input).match {
      case UNKNOWN() => startRequest(emptyAsyncState)

      case PRESENT() | STARTED() => if (replaceIfExist) startRequest(cachedRequests(input).getVariable)

      case FAILED(_) | DELETED() => startRequest(cachedRequests(input).getVariable)
    }
  }

  private def ensureCache(input: I, forceReloading: CachedRequest[I, O] => Boolean = _ => false): CachedRequest[I, O] = syncLock.synchronized {
    cachedRequests.get(input) match {
      case None =>
        cache_misses += 1
        startExecution(input, emptyAsyncState)
      case Some(request) if forceReloading(request) || request.isInstanceOf[DeletedRequest[?, ?]] =>
        cacheLogger.logInfo(s"Forced reloading of input ${formatInputForLogging(input)} (element in cache: $request)")
        startExecution(input, request.getVariable)
      case Some(request) =>
        cacheLogger.logInfo(s"Cache hit for ${formatInputForLogging(input)} with age of element: ${request.requestCompletedAt}")
        cache_hits += 1
        request
    }
  }

  private def startExecution(input: I, outputVar: State[AsyncDataState[Nothing, O]]): CachedRequest[I, O] = syncLock.synchronized {
    cacheLogger.logInfo("requested execution for " + formatInputForLogging(input))
    registerRequest(input, outputVar)(function.executeAsync(input, None)(using ExecutionContext.global))
  }

  private def registerRequest(input: I, outputVar: State[AsyncDataState[Nothing, O]])(loading: => Future[O]): CachedRequest[I, O] = {
    val request = StartedRequest(this, input, outputVar)
    // Install before invoking the loader, which may synchronously reenter the cache.
    cachedRequests.put(input, request)
    evictBeyondCapacity(input)
    completeRequest(request, Try(loading).fold(Future.failed, identity))
    request
  }

  /** Evicts the oldest entries beyond `capacity`, except loading ones (whose waiters expect them) and `kept`. */
  private def evictBeyondCapacity(kept: I): Unit = capacity.foreach { limit =>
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
      case existing =>
        val state = existing.fold(emptyAsyncState)(_.getVariable)
        cachedRequests.put(input, SucceededRequest(this, state, output))
        evictBeyondCapacity(input)
        state.set(AsyncDataSuccess(output))
    }
  }

  /** Registers a failure known without loading, completing any load of it. */
  private def informAboutFailure(input: I, cause: Throwable): Unit = syncLock.synchronized {
    cachedRequests.get(input) match {
      case Some(started: StartedRequest[I, O]) => started.failed(input, cause)
      case existing =>
        val state = existing.fold(emptyAsyncState)(_.getVariable)
        cachedRequests.put(input, FailedRequest(this, input, state, cause))
        evictBeyondCapacity(input)
        cacheLogger.logExceptionWarn(s"Computing failed for input '${formatInputForLogging(input)}'", cause)
        state.set(AsyncDataFailed(SerializedException(cause), None))
    }
  }

  /** [[EvaDataCacheWithContext.loadWithContext]]. */
  protected final def loadWith(input: I)(context: Option[O] => C): Future[O] = {
    val (request, previous, start) = syncLock.synchronized {
      cachedRequests.get(input) match {
        case Some(running: StartedRequest[I, O]) =>
          cache_hits += 1
          (running, None, false)
        case existing =>
          cache_misses += 1
          val started = StartedRequest(this, input, existing.fold(emptyAsyncState)(_.getVariable))
          cachedRequests.put(input, started)
          evictBeyondCapacity(input)
          (started, existing.flatMap(_.outputIfPresent), true)
      }
    }
    if start then {
      cacheLogger.logInfo("requested execution with context for " + formatInputForLogging(input))
      Try(function.executeAsync(input, Some(context(previous)))(using ExecutionContext.global)).fold(Future.failed, identity).onComplete {
        case Success(output) => request.succeeded(output)
        case Failure(error) => previous.fold(request.failed(input, error))(request.failedKeeping(_, error))
      }(using ExecutionContext.parasitic)
    }
    request.createFuture
  }

  def removeFromCache(toDelete: Seq[I] = List()): Unit = syncLock.synchronized {
    cachedRequests.synchronized {
      toDelete.foreach(curInput =>
        cachedRequests.get(curInput).foreach(curRequest =>
          cachedRequests.put(curInput, DeletedRequest(this, curInput, curRequest.getVariable))))
    }
  }

  def cacheCopy(): Map[I, O] = syncLock.synchronized {
    cachedRequests.iterator.flatMap((input, request) => request.outputIfPresent.map(input -> _)).toMap
  }

  def loadAllAsFuture(inputs: IterableOnce[I])(implicit ec: ExecutionContext): Future[Map[I, Either[Throwable, O]]] = syncLock.synchronized {
    loadEach(inputs)(input => loadAsFuture(input))
  }

  def loadAllAsFuture(inputs: IterableOnce[I], maximumAge: Instant)(implicit ec: ExecutionContext): Future[Map[I, Either[Throwable, O]]] = syncLock.synchronized {
    loadEach(inputs)(input => loadAsFuture(input, maximumAge))
  }

  private def loadEach(inputs: IterableOnce[I])(load: I => Future[O])(implicit ec: ExecutionContext): Future[Map[I, Either[Throwable, O]]] = {

    def handleInput(input: I): Future[(I, Either[Throwable, O])] =
      load(input)
        .map(res => input -> Right(res))
        .recover { case e: Throwable => input -> Left(e) }

    Future.traverse(inputs.iterator.toList)(handleInput).map(_.toMap)
  }

  def loadAsFuture(input: I, maximumAge: Instant)(implicit ec: ExecutionContext): Future[O] = syncLock.synchronized {
    cachedRequests.synchronized {
      ensureCache(input, (cache: CachedRequest[I, O]) => cache.requestCompletedAt.forall(_.isBefore(maximumAge)))
    }.createFuture
  }

  def loadAsFuture(input: I, forceReloading: Boolean = false)(implicit ec: ExecutionContext): Future[O] = syncLock.synchronized {
    cachedRequests.synchronized {
      ensureCache(input, _ => forceReloading).createFuture
    }
  }

  def loadIntoVariable(input: I, forceReloading: Boolean = false)(implicit ec: ExecutionContext): AsyncData[Nothing, O] = syncLock.synchronized {
    cachedRequests.synchronized {
      val state: State[AsyncDataState[Nothing, O]] = ensureCache(input, _ => forceReloading).getVariable
      AsyncState(state.observable)
    }
  }

  def reloadAll()(implicit ec: ExecutionContext): Unit = syncLock.synchronized {
    cachedRequests.synchronized {
      val allKeys = cachedRequests.keys.toList
      removeFromCache(allKeys)
      allKeys.foreach(input => loadIntoVariable(input, forceReloading = true)(using ec))
    }
  }

  // logging

  private def formatInputForLogging(in: I): String = logging.formatInput(in)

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
    function: CacheFunction[I, Nothing, O],
    logging: CacheLoggingConfig[I, O] = CacheLoggingConfig[I, O](),
    retryFailedOnNextFetch: Boolean = true,
    capacity: Option[Int] = None
) extends EvaDataCacheBase[I, Nothing, O](baseLogger, function, logging, retryFailedOnNextFetch, capacity)

/** The cache of outputs per input whose loads may give its function the request's context (e.g. whether a grading is
  * forced); loads without one give `None`.
  */
final class EvaDataCacheWithContext[I, C, O](
    baseLogger: Logger,
    function: CacheFunction[I, C, O],
    logging: CacheLoggingConfig[I, O] = CacheLoggingConfig[I, O](),
    retryFailedOnNextFetch: Boolean = true,
    capacity: Option[Int] = None
) extends EvaDataCacheBase[I, C, O](baseLogger, function, logging, retryFailedOnNextFetch, capacity) {
  /** Joins the running load of `input`, or computes it anew with the context that `context` makes from the output
    * kept for `input` (if any). The load is registered before `function` runs, so a load it causes joins it, and its
    * output is kept before its callers see it, so a continuation starts anew. A failed load keeps the earlier output
    * and fails only its callers.
    */
  def loadWithContext(input: I)(context: Option[O] => C): Future[O] = loadWith(input)(context)
}

object EvaDataCacheBase {

  /** The output is not available without waiting: it is loading, or its function is asynchronous. */
  final class NotAvailableSynchronously(input: String)
      extends Exception(s"The output for '$input' is not available synchronously; it is loading.")



  private[storage] trait CachedRequest[I, O] {

    val associatedStore: EvaDataCacheBase[I, ?, O]

    val outputIfPresent: Option[O]

    def createFuture: Future[O]

    def getVariable: State[AsyncDataState[Nothing, O]]

    def requestCompletedAt: Option[Instant] = None

    def associatedStatus: CacheElementStatus

  }

  private[storage] case class SucceededRequest[I, O](associatedStore: EvaDataCacheBase[I, ?, O], outputVar: State[AsyncDataState[Nothing, O]], output: O, timestamp: Instant = Instant.now()) extends CachedRequest[I, O] {

    override val outputIfPresent: Option[O] = Some(output)

    def createFuture: Future[O] = Future.successful(output)

    def getVariable: State[AsyncDataState[Nothing, O]] = outputVar

    override def requestCompletedAt: Option[Instant] = Some(timestamp)

    override def associatedStatus: CacheElementStatus = PRESENT()
  }

  private[storage] case class FailedRequest[I, O](associatedStore: EvaDataCacheBase[I, ?, O], input: I, outputVar: State[AsyncDataState[Nothing, O]], cause: Throwable, timestamp: Instant = Instant.now()) extends CachedRequest[I, O] {

    override val outputIfPresent: Option[O] = None

    def createFuture: Future[O] = {
      if (!associatedStore.retryFailedOnNextFetch) Future.failed(cause)
      else associatedStore.startExecution(input, outputVar).createFuture
    }

    def getVariable: State[AsyncDataState[Nothing, O]] = outputVar

    override def requestCompletedAt: Option[Instant] = Some(timestamp)

    override def associatedStatus: CacheElementStatus = FAILED(SerializedException(cause))
  }

  private[storage] case class DeletedRequest[I, O](associatedStore: EvaDataCacheBase[I, ?, O], input: I, outputVar: State[AsyncDataState[Nothing, O]]) extends CachedRequest[I, O] {

    override val outputIfPresent: Option[O] = None

    def createFuture: Future[O] = associatedStore.startExecution(input, outputVar).createFuture

    def getVariable: State[AsyncDataState[Nothing, O]] = outputVar

    override def associatedStatus: CacheElementStatus = DELETED()
  }

  private[storage] case class StartedRequest[I, O](associatedStore: EvaDataCacheBase[I, ?, O], input: I, outputVar: State[AsyncDataState[Nothing, O]]) extends CachedRequest[I, O] {

    override val outputIfPresent: Option[O] = None

    private val completion = Promise[O]()

    def getVariable: State[AsyncDataState[Nothing, O]] = outputVar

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
      val publish = replaceIfCurrent(input, SucceededRequest(associatedStore, outputVar, output))
      if publish then {
        associatedStore.cacheLogger.logInfo(s"Successfully calculated output: '${associatedStore.formatInputForLogging(input)}' -> '${associatedStore.formatOutputForLogging(output)}'")
        outputVar.set(AsyncDataSuccess(output))
      }
      completion.trySuccess(output)
    }

    def failed(input: I, cause: Throwable): Unit = {
      val publish = replaceIfCurrent(input, FailedRequest(associatedStore, input, outputVar, cause))
      if publish then {
        associatedStore.cacheLogger.logExceptionWarn(s"Ignoring since fetching failed for input '${associatedStore.formatInputForLogging(input)}", cause)
        outputVar.set(AsyncDataFailed(SerializedException(cause), None))
      }
      completion.tryFailure(cause)
    }

    /** Fails the callers but keeps `previous` as the output ([[EvaDataCacheWithContext.loadWithContext]]). */
    def failedKeeping(previous: O, cause: Throwable): Unit = {
      if replaceIfCurrent(input, SucceededRequest(associatedStore, outputVar, previous)) then
        associatedStore.cacheLogger.logExceptionWarn(s"Kept the earlier output since loading failed for input '${associatedStore.formatInputForLogging(input)}'", cause)
      completion.tryFailure(cause)
    }

    override def associatedStatus: CacheElementStatus = STARTED()
  }
}
