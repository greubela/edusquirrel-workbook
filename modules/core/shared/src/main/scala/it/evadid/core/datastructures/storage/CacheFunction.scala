package it.evadid.core.datastructures.storage

import scala.concurrent.{ExecutionContext, Future}

/** How an [[AsyncDataCache]] computes the output of an input. A synchronous function can also answer at once
  * ([[AsyncDataCache.tryLoadingSync]]); an asynchronous one (a fetch, a worker request) only by a `Future`.
  */
sealed trait CacheFunction[I, O] {
  def executeAsync(in: I)(using ExecutionContext): Future[O]
  def canExecuteSync: Boolean
}

/** Computes on the caller's thread; asynchronous requests compute in a `Future` on the given context. */
final case class SyncCacheFunction[I, O](func: I => O) extends CacheFunction[I, O] {
  override val canExecuteSync: Boolean = true
  override def executeAsync(in: I)(using ExecutionContext): Future[O] = Future(func(in))
  def executeSync(in: I): O = func(in)
}

final case class AsyncCacheFunction[I, O](func: I => Future[O]) extends CacheFunction[I, O] {
  override val canExecuteSync: Boolean = false
  override def executeAsync(in: I)(using ExecutionContext): Future[O] = func(in)
}
