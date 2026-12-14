package it.evadid.core.datastructures.storage

import it.evadid.core.datastructures.storage.EvaDataCacheBase.*
import it.evadid.util.logging.Logger

import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success, Try}

/** The cache of outputs per input whose loads may give its function the request's context (e.g. whether a grading is
  * forced); loads without one give `None`.
  */
final class EvaDataCacheWithContext[I, C, O](
    baseLogger: Logger,
    function: AsyncCacheFunctionWithContext[I, C, O],
    logging: CacheLoggingConfig[I, O] = CacheLoggingConfig[I, O](),
    retryFailedOnNextFetch: Boolean = true,
    capacity: Option[Int] = None
) extends EvaDataCacheBase[I, O](baseLogger, AsyncCacheFunction(input => function.calculateResult(input)(None)), logging,
    retryFailedOnNextFetch, capacity) {
  /** Joins the running load of `input`, or computes it anew with the context that `context` makes from the output
    * kept for `input` (if any). The load is registered before `function` runs, so a load it causes joins it, and its
    * output is kept before its callers see it, so a continuation starts anew. A failed load keeps the earlier output
    * and fails only its callers.
    */
  def loadWithContext(input: I)(context: Option[O] => C): Future[O] = {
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
      Try(function.calculateResult(input)(Some(context(previous)))).fold(Future.failed, identity).onComplete {
        case Success(output) => request.succeeded(output)
        case Failure(error) => previous.fold(request.failed(input, error))(request.failedKeeping(_, error))
      }(using ExecutionContext.parasitic)
    }
    request.createFuture
  }
}

