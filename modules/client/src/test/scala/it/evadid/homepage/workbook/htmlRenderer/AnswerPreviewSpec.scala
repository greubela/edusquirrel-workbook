package it.evadid.homepage.workbook.htmlRenderer

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.UiDomSuite
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.interactions.basic.TextInteraction
import org.scalajs.dom

/** The class overview shows learners' answers in the renderers' own views ([[AnswerView]]) on copies: what is changed
  * there must never reach the page's answers.
  */
class AnswerPreviewSpec extends UiDomSuite {
  test("an answer preview shows the given answer in the renderer's view, and changes to it stay in the copy") {
    val essay = TextInteraction(ElementId("preview-essay"))
    inOpenWorkbook(essay) {
      val preview = AnswerPreview.of(pageInfo, essay, "Antwort des Kindes")
      assert(preview.nonEmpty, "a text answer has a view")
      val unmount = mount(div(preview.toSeq.flatMap(_.content)))
      try {
        val area = dom.document.querySelectorAll("textarea").toSeq.collectFirst { case a: dom.HTMLTextAreaElement => a }
        assertEquals(area.map(_.value), Some("Antwort des Kindes"))
        area.foreach { field =>
          typeInto(field, "geändert")
          dispatch(field, "blur")
        }
        assertEquals(pageInfo.interactions.currentState(essay).value, "", "the page's answer stays as it was")
      } finally unmount()
    }
  }
}
