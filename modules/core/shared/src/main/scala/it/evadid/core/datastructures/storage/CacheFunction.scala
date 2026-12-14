package it.evadid.core.datastructures.storage

import scala.concurrent.{ExecutionContext, Future}

/** How an [[EvaDataCacheWithContext]] computes the output of an input, given the context of the request that loads it
  * (`None` for loads without one). The output is cached per input, whatever its context. A synchronous function can
  * also answer at once ([[EvaDataCacheWithContext.tryLoadingSync]]); an asynchronous one (a fetch, a worker request)
  * only by a `Future`. Functions without a context ignore it and fit every cache.
  */
sealed trait CacheFunction[I, -C, O] {
  def executeAsync(in: I, context: Option[C])(using ExecutionContext): Future[O]
  def canExecuteSync: Boolean
}

/** Computes on the caller's thread; asynchronous requests compute in a `Future` on the given context. */
final case class SyncCacheFunction[I, O](func: I => O) extends CacheFunction[I, Any, O] {
  override val canExecuteSync: Boolean = true
  override def executeAsync(in: I, context: Option[Any])(using ExecutionContext): Future[O] = Future(func(in))
  def executeSync(in: I): O = func(in)
}

final case class AsyncCacheFunction[I, O](func: I => Future[O]) extends CacheFunction[I, Any, O] {
  override val canExecuteSync: Boolean = false
  override def executeAsync(in: I, context: Option[Any])(using ExecutionContext): Future[O] = func(in)
}

/** An asynchronous function whose output also depends on the request's context (e.g. whether a grading is forced). */
final case class AsyncCacheFunctionWithContext[I, C, O](calculateResult: I => Option[C] => Future[O]) extends CacheFunction[I, C, O] {
  override val canExecuteSync: Boolean = false
  override def executeAsync(in: I, context: Option[C])(using ExecutionContext): Future[O] = calculateResult(in)(context)
}
