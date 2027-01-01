package it.evadid.homepage.workbook.htmlRenderer

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.UiDomSuite
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.interactions.slideshow.Slideshow
import org.scalajs.dom

/** The class overview shows learners' answers in the renderers' own views ([[AnswerView]]) on copies: what is changed
  * there must never reach the page's answers.
  */
class AnswerPreviewSpec extends UiDomSuite {
  test("an answer preview shows the given answer in the renderer's view, and changes to it stay in the copy") {
    val essay = TextInteraction(ElementId("preview-essay"))
    inOpenWorkbook(essay) {
      val preview = AnswerPreview.of(pageInfo, essay, "Antwort des Kindes", InteractionHistory.empty(essay.interactionFormat), editable = false)
      assert(preview.nonEmpty, "a text answer has a view")
      val unmount = mount(div(preview.toSeq))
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

  test("showing a slideshow on the page records its first slide as seen; a preview of a learner's slideshow records nothing") {
    val deck = Slideshow(ElementId("preview-deck"), (0 to 1).map(i => ContentDisplay(ElementId(s"preview-slide-$i"),
      WorkbookContent(LanguageMapContentId(s"test/slide$i")))))
    inOpenWorkbook(deck) {
      val preview = AnswerPreview.of(pageInfo, deck, deck.showing(1).get, InteractionHistory.empty(deck.interactionFormat), editable = false)
      assert(preview.nonEmpty, "a slideshow answer has a view")
      mounted(div(preview.toSeq))(_ => assert(pageInfo.interactions.currentHistory(deck).latestGiven.isEmpty, "the preview records nothing"))
      mounted(HtmlRenderFactory.render(pageInfo, deck).getDomElement())(_ =>
        assertEquals(pageInfo.interactions.currentHistory(deck).latestGiven.map(_.value), Some(deck.defaultValue)))
    }
  }
}
