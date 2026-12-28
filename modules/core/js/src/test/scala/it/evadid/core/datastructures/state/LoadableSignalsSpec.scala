package it.evadid.core.datastructures.state

import it.evadid.core.util.browser.Polling.pollUntil
import com.raquo.airstream.ownership.ManualOwner
import com.raquo.airstream.state.Var
import it.evadid.core.util.browser.JsDomSuite

import scala.concurrent.Promise
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

class LoadableSignalsSpec extends JsDomSuite {
  override protected def domGlobals: List[String] = Nil

  test("the status of the latest request is pending until its own result arrives; an earlier result is never shown") {
    val owner = new ManualOwner
    val results = Map(1 -> Promise[String](), 2 -> Promise[String]())
    val requests = Var(1)
    val status = LoadableSignals.latestOf(requests.signal)(results(_).future).observe(using owner)
    assertEquals(status.now(), Loadable.Pending)
    requests.set(2)
    results(1).success("first")
    tick(20).flatMap { _ =>
      assertEquals(status.now(), Loadable.Pending, "the result of a superseded request is not shown")
      results(2).failure(IllegalStateException("offline"))
      pollUntil(status.now() != Loadable.Pending)
    }.map { _ =>
      status.now() match {
        case failed: Loadable.Failed => assertEquals(failed.message, "offline")
        case other => fail(s"expected a failure, got $other")
      }
      owner.killSubscriptions()
    }
  }
}
