package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.{ClipboardStub, UiDomSuite}
import it.evadid.homepage.webElements.ClipboardStub.waited
import org.scalajs.dom

import scala.concurrent.ExecutionContext

class ConfirmingButtonSpec extends UiDomSuite {
  private given ExecutionContext = ExecutionContext.global

  private val labels = ConfirmingButton.Labels(Val("Copy"), Val("Copied"), Val("Failed"))

  private def icon(root: dom.Element): String = root.querySelector(".ui-icon").getAttribute("style")

  test("a copy shows a check and the copied label on the button, then the button as before") {
    ClipboardStub(accepts = true) { written =>
      mountedAsync(ConfirmingButton.copying(UiIcon.Link, () => "https://example.org/task", labels)) { root =>
        assertEquals(root.getAttribute("title"), "Copy")
        click(root)
        waited(10).flatMap { _ =>
          assertEquals(written.toSeq, Seq("https://example.org/task"))
          assertEquals(root.getAttribute("title"), "Copied")
          assert(root.classList.contains("confirming-button--done"))
          assert(icon(root).contains("copied.svg"))
          waited(ConfirmingButton.confirmationMillis + 50)
        }.map { _ =>
          assertEquals(root.getAttribute("title"), "Copy")
          assert(!root.classList.contains("confirming-button--done"))
          assert(icon(root).contains("link.svg"))
        }
      }
    }
  }

  test("a refused copy shows a warning and the failed label") {
    ClipboardStub(accepts = false) { written =>
      mountedAsync(ConfirmingButton.copying(UiIcon.Link, () => "https://example.org/task", labels)) { root =>
        click(root)
        waited(10).map { _ =>
          assertEquals(written.toSeq, Nil)
          assertEquals(root.getAttribute("title"), "Failed")
          assert(root.classList.contains("confirming-button--failed"))
          assert(icon(root).contains("warning.svg"))
        }
      }
    }
  }
}
