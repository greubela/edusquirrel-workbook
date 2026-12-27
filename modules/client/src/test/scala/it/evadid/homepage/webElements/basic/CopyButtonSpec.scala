package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.UiDomSuite
import org.scalajs.dom

import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.scalajs.js

class CopyButtonSpec extends UiDomSuite {
  private given ExecutionContext = ExecutionContext.global

  private val labels = CopyButton.Labels(Val("Copy"), Val("Copied"), Val("Failed"))

  private def waited(millis: Double): Future[Unit] = {
    val done = Promise[Unit]()
    js.timers.setTimeout(millis)(done.success(()))
    done.future
  }

  /** Runs `body` with a clipboard that keeps what is written to it, or refuses every write. */
  private def withClipboard[T](accepts: Boolean)(body: js.Array[String] => Future[T]): Future[T] = {
    val navigator = dom.window.navigator.asInstanceOf[js.Dynamic]
    val previous = js.Dynamic.global.Object.getOwnPropertyDescriptor(navigator, "clipboard")
    val written = js.Array[String]()
    val clipboard = js.Dynamic.literal(writeText = (text: String) =>
      if accepts then { written.push(text); js.Promise.resolve[Unit](()) } else js.Promise.reject("denied"))
    js.Dynamic.global.Object.defineProperty(navigator, "clipboard", js.Dynamic.literal(value = clipboard, configurable = true))
    body(written).transform { result =>
      if js.isUndefined(previous) then js.special.delete(navigator, "clipboard")
      else js.Dynamic.global.Object.defineProperty(navigator, "clipboard", previous)
      result
    }
  }

  private def icon(root: dom.Element): String = root.querySelector(".ui-icon").getAttribute("style")

  test("a copy shows a check and the copied label on the button, then the button as before") {
    withClipboard(accepts = true) { written =>
      mountedAsync(CopyButton(UiIcon.Link, () => "https://example.org/task", labels)) { root =>
        assertEquals(root.getAttribute("title"), "Copy")
        click(root)
        waited(10).flatMap { _ =>
          assertEquals(written.toSeq, Seq("https://example.org/task"))
          assertEquals(root.getAttribute("title"), "Copied")
          assert(root.classList.contains("copy-button--copied"))
          assert(icon(root).contains("copied.svg"))
          waited(CopyButton.confirmationMillis + 50)
        }.map { _ =>
          assertEquals(root.getAttribute("title"), "Copy")
          assert(!root.classList.contains("copy-button--copied"))
          assert(icon(root).contains("link.svg"))
        }
      }
    }
  }

  test("a refused copy shows a warning and the failed label") {
    withClipboard(accepts = false) { written =>
      mountedAsync(CopyButton(UiIcon.Link, () => "https://example.org/task", labels)) { root =>
        click(root)
        waited(10).map { _ =>
          assertEquals(written.toSeq, Nil)
          assertEquals(root.getAttribute("title"), "Failed")
          assert(root.classList.contains("copy-button--failed"))
          assert(icon(root).contains("warning.svg"))
        }
      }
    }
  }
}
