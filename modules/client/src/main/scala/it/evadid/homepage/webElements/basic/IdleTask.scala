package it.evadid.homepage.webElements.basic

import scala.scalajs.js

/** Runs work when the browser is idle (`requestIdleCallback`), or shortly after where it offers none (Safari). */
object IdleTask {
  def apply(run: () => Unit): Unit =
    if js.typeOf(js.Dynamic.global.requestIdleCallback) == "function" then
      js.Dynamic.global.requestIdleCallback((() => run()): js.Function0[Unit])
    else js.timers.setTimeout(50)(run())
}
