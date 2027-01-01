package it.evadid.homepage.webElements.basic

import com.raquo.airstream.ownership.ManualOwner
import com.raquo.airstream.state.Var
import com.raquo.laminar.api.L.{dialogTag, onMountCallback, render}
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import org.scalajs.dom

import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.scalajs.js

/** Previews take turns: one per browser task, in the order they asked (here, without an `IntersectionObserver`, all
  * count as near the view), and a preview whose owner ended never gets one. An open dialog covers the page behind it.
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

  test("an open dialog sends the page's previews to idle time; improvements wait until they are in sight") {
    val owner = new ManualOwner
    val behind = dom.document.createElement("div")
    val improved = dom.document.createElement("div")
    val inside = dom.document.createElement("div")
    val dialogs = dom.document.createElement("div")
    Seq(behind, improved, dialogs).foreach(dom.document.body.appendChild)
    val dialog = render(dialogs, dialogTag(ModalDialog.whileMounted(() => ()), onMountCallback(_.thisNode.ref.appendChild(inside))))
    val granted = Var(Vector.empty[String])

    def wait(millis: Int): Future[Unit] = {
      val waited = Promise[Unit]()
      js.timers.setTimeout(millis)(waited.success(()))
      waited.future
    }

    val behindDrawn = PreviewTurns.turnFor(behind, owner).map(_ => granted.update(_ :+ "behind"))
    val insideDrawn = PreviewTurns.turnFor(inside, owner).map(_ => granted.update(_ :+ "inside"))
    val improvement = PreviewTurns.idleTurnFor(improved, owner).map(_ => granted.update(_ :+ "improved"))
    (for {
      _ <- behindDrawn
      _ <- insideDrawn
      _ <- wait(100)
      waiting = improvement.isCompleted
      _ = dialog.unmount()
      _ <- improvement
    } yield {
      assertEquals(granted.now(), Vector("inside", "behind", "improved"),
        "the dialog's preview first, the covered one in idle time, the improvement once uncovered")
      assert(!waiting, "a covered improvement waits")
    }).andThen(_ => {
      dialogs.remove();
      behind.remove();
      improved.remove();
      owner.killSubscriptions()
    })
  }
}
