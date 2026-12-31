package it.evadid.core.datastructures.state

import it.evadid.core.util.browser.Polling.pollUntil
import com.raquo.airstream.ownership.ManualOwner
import com.raquo.airstream.state.Var
import it.evadid.core.util.browser.JsDomSuite
import it.evadid.core.datastructures.language.MessageText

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

  test("the latest result stays, pending while the next request loads and outdated where it yields none") {
    val owner = new ManualOwner
    val results = Map(1 -> Promise[Either[MessageText, String]](), 2 -> Promise[Either[MessageText, String]](),
      3 -> Promise[Either[MessageText, String]]())
    val requests = Var(1)
    val latest = LoadableSignals.latestResultOf(requests.signal)(results(_).future).observe(using owner)
    assertEquals(latest.now(), LatestResult(None, 1, Freshness.Pending), "nothing before the first result")
    val unreadable = MessageText.Untranslated("unreadable")
    assertEquals(LatestResult.after(None, 0, Loadable.Ready(Left(unreadable))), LatestResult(None, 0, Freshness.Outdated(unreadable)),
      "a first state without a result says why")
    results(1).success(Right("first"))
    (for {
      _ <- pollUntil(latest.now().value.nonEmpty)
      _ = assertEquals(latest.now(), LatestResult(Some("first"), 1, Freshness.Current))
      _ = requests.set(2)
      _ = assertEquals(latest.now(), LatestResult(Some("first"), 1, Freshness.Pending))
      _ = results(2).success(Left(MessageText.Untranslated("unreadable")))
      _ <- pollUntil(latest.now().freshness != Freshness.Pending)
      _ = assertEquals(latest.now(), LatestResult(Some("first"), 1, Freshness.Outdated(MessageText.Untranslated("unreadable"))))
      _ = requests.set(3)
      _ = results(3).success(Right("third"))
      _ <- pollUntil(latest.now().from == 3)
    } yield assertEquals(latest.now(), LatestResult(Some("third"), 3, Freshness.Current))).andThen(_ => owner.killSubscriptions())
  }
}
