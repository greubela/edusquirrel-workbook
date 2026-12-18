package it.evadid.facades

import it.evadid.core.util.browser.FetchFromRemote
import it.evadid.core.util.browser.NativeResource

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.util.Try

/** Loading shares code readiness; resource handles remain consumer-owned. */
trait EvaExternalDependency[T] {
  def preload(): Future[Unit]

  def createInstance(): Future[T]
}

/** A facade's native code: `resources`, run in order through [[FetchFromRemote.getAsResource]] (which shares and
  * retries each run), then `install`ed with their results unless `available` says the code is usable already.
  * `install` must be idempotent: concurrent first calls may both run it. A preload that missed a deadline fails, but
  * the runtime is still installed once its resources have run, so a late runtime becomes available by itself.
  */
final class NativeRuntime(resources: Seq[NativeResource], val available: () => Boolean,
    install: Seq[js.Any] => Unit = _ => (), fetch: () => FetchFromRemote = () => FetchFromRemote.singleton) {

  def preload(): Future[Unit] =
    if available() then Future.unit
    else {
      val loading = Future.fromTry(Try(fetch().getAsResources(resources))).flatten.map(install)
      loading.failed.foreach(_ => whenRun().foreach(results => if !available() then install(results)))
      loading
    }

  /** Ready once the resources have run, however long that takes: [[preload]] without its deadlines. Fails only when a
    * resource fails to load.
    */
  def loaded(): Future[Unit] =
    if available() then Future.unit else whenRun().map(results => if !available() then install(results))

  /** All resources run in order, without deadline; fails with the first failed run. */
  private def whenRun(): Future[Seq[js.Any]] =
    // Hinted as getAsResources does, so a later hint never fetches a resource a second time.
    fetch().hint(resources)
    resources.foldLeft(Future.successful(Vector.empty[js.Any]))((results, resource) =>
      results.flatMap(done => fetch().whenRun(resource).map(done :+ _)))

  /** Handles made by `create` once this runtime is ready. */
  def dependency[T](create: => T): ExternalDependency[T] = new ExternalDependency(this, () => create)
}

/** The synchronous entry point is for renderers that have already awaited readiness. */
final class ExternalDependency[T](runtime: NativeRuntime, create: () => T) extends EvaExternalDependency[T] {
  override def preload(): Future[Unit] = runtime.preload()

  def createLoadedInstance(): T = {
    require(runtime.available(), "External dependency has not been preloaded")
    create()
  }

  override def createInstance(): Future[T] = preload().map(_ => createLoadedInstance())
}
