package it.evadid.core.util.concurrent

import scala.concurrent.{Future, Promise}
import scala.scalajs.js

/** Continues work in a later task of the event loop, so that the page can render and handle input in between (futures
  * alone continue in microtasks, before the page gets its turn).
  */
object NextTask {
  def apply(): Future[Unit] = {
    val promise = Promise[Unit]()
    js.timers.setTimeout(0)(promise.success(()))
    promise.future
  }
}
