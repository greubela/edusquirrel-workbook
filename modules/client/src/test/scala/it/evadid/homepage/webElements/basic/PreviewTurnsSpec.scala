package it.evadid.homepage.webElements.basic

import com.raquo.airstream.ownership.ManualOwner
import com.raquo.airstream.state.Var
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import org.scalajs.dom

import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.scalajs.js

/** Previews take turns: one per browser task, in the order they asked (here, without an `IntersectionObserver`, all
  * count as near the view), and a preview whose owner ended never gets one.
  */
class PreviewTurnsSpec extends EditorDomSuite {
  private given ExecutionContext = ExecutionContext.global

  test("previews draw one per browser task, in order; an ended preview gets no turn") {
    val granted = Var(Vector.empty[(String, Vector[String])])
    val owners = List("first", "ended", "last").map(_ -> new ManualOwner).toMap

    def ask(name: String): Future[Unit] =
      PreviewTurns.turnFor(dom.document.createElement("div"), owners(name)).map { _ =>
        // The turns granted before this one, as this one starts drawing.
        granted.update(all => all :+ (name -> all.map(_._1)))
      }

    val first = ask("first")
    val ended = ask("ended")
    val last = ask("last")
    owners("ended").killSubscriptions()
    val waited = Promise[Unit]()
    js.timers.setTimeout(100)(waited.success(()))
    for {
      _ <- first
      _ <- last
      _ <- waited.future
    } yield {
      assertEquals(granted.now(), Vector("first" -> Vector.empty, "last" -> Vector("first")))
      assert(!ended.isCompleted, "the ended preview never draws")
    }
  }
}
