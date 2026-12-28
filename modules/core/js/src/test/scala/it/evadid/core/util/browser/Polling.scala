package it.evadid.core.util.browser

import scala.concurrent.{Future, Promise}
import scala.scalajs.js
import scala.util.Try

/** The tests' one way to wait for what a page computes in Futures or after a debounce. */
object Polling {
  /** Polls every 10 ms until `condition` holds, failing with `clue` after `attempts` polls; a condition that throws has
    * not held yet.
    */
  def pollUntil(condition: => Boolean, clue: => String = "", attempts: Int = 300): Future[Unit] = {
    val promise = Promise[Unit]()

    def poll(remaining: Int): Unit =
      if Try(condition).getOrElse(false) then promise.success(())
      else if remaining <= 0 then promise.failure(AssertionError(s"Condition not reached. $clue"))
      else js.timers.setTimeout(10)(poll(remaining - 1))

    poll(attempts)
    promise.future
  }
}
