package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp.fullInfo
import it.evadid.homepage.webElements.ClipboardStub
import it.evadid.homepage.webElements.ClipboardStub.waited
import it.evadid.homepage.webElements.basic.ConfirmingButton
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.sync.UpdateImportance
import org.scalajs.dom

import scala.concurrent.ExecutionContext
import scala.scalajs.js

/** The History row's copy and paste of answers ([[AnswerClipboard]]). */
class AnswerClipboardSpec extends EditorDomSuite {
  private given ExecutionContext = ExecutionContext.global

  private val task = TextInteraction(ElementId("clipboard-task"))
  private val other = TextInteraction(ElementId("clipboard-other"))
  private val codecs = InteractionFormat.codecsFor(task.interactionFormat)

  private def buttons: Element = div(AnswerClipboard(fullInfo, task))

  private def copyButton(root: dom.Element) = root.querySelectorAll("button")(0).asInstanceOf[dom.html.Button]
  private def pasteButton(root: dom.Element) = root.querySelectorAll("button")(1).asInstanceOf[dom.html.Button]

  test("copying writes the answer in its envelope, and pasting it back makes it the answer") {
    inOpenWorkbookAsync(task, other) {
      fullInfo.interactions.setStateFromUserInteraction(task, "kopiert", UpdateImportance.MAJOR)
      ClipboardStub(accepts = true) { clipboard =>
        val element = buttons
        val close = mount(element)
        copyButton(element.ref).click()
        waited(10).flatMap { _ =>
          assertEquals(clipboard.toSeq, Seq(codecs.answerText("kopiert", task.elementId)))
          fullInfo.interactions.setStateFromUserInteraction(task, "geändert", UpdateImportance.MAJOR)
          pasteButton(element.ref).click()
          waited(10)
        }.map { _ =>
          assertEquals(fullInfo.interactions.currentValue(task), "kopiert")
          assert(pasteButton(element.ref).classList.contains("confirming-button--done"))
        }.andThen(_ => close())
      }
    }
  }

  test("another task's answer pastes only on a second click; other text is refused") {
    inOpenWorkbookAsync(task, other) {
      fullInfo.interactions.setStateFromUserInteraction(task, "eigene", UpdateImportance.MAJOR)
      ClipboardStub(accepts = true, js.Array(codecs.answerText("fremde", other.elementId))) { clipboard =>
        val element = buttons
        val close = mount(element)
        pasteButton(element.ref).click()
        waited(10).flatMap { _ =>
          assertEquals(fullInfo.interactions.currentValue(task), "eigene", "the first click only asks")
          assert(pasteButton(element.ref).classList.contains("confirming-button--asking"))
          pasteButton(element.ref).click()
          assertEquals(fullInfo.interactions.currentValue(task), "fremde")
          clipboard.push("kein Antwort-Text")
          waited(ConfirmingButton.confirmationMillis + 50)
        }.flatMap { _ =>
          pasteButton(element.ref).click()
          waited(10)
        }.map { _ =>
          assert(pasteButton(element.ref).classList.contains("confirming-button--failed"))
          assertEquals(fullInfo.interactions.currentValue(task), "fremde")
        }.andThen(_ => close())
      }
    }
  }
}
