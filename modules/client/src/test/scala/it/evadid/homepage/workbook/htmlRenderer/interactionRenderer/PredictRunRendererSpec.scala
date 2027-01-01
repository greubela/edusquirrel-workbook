package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.homepage.webElements.UiDomSuite
import it.evadid.homepage.workbook.htmlRenderer.{AnswerPreview, HtmlRenderFactory}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.predictRun.PredictRunInteraction
import it.evadid.workbook.sync.UpdateImportance
import org.scalajs.dom

/** Predicting before running: what the run waits for, and what it changes on the page. */
class PredictRunRendererSpec extends UiDomSuite {
  private val guess = TextInteraction(ElementId("guess"))
  private val run = PredictRunInteraction.drawing(ElementId("run"), ProgrammingState.fromRaw("from turtle import *\n\nforward(10)", Python, Set(KnownDependencies.turtle)), guess.elementId)

  private def line(root: dom.Element, id: String) = one(root, s"[data-element-id='$id']")

  test("the result is covered until the program runs after a prediction, which then stands beside it and is settled") {
    inOpenWorkbook(guess, run) {
      mounted(div(Seq(guess, run).map(HtmlRenderFactory.render(pageInfo, _).getDomElement()))) { root =>
        def start = one(root, ".predict-run__cover button").asInstanceOf[dom.html.Button]

        assert(start.disabled, "there is no prediction yet")
        assertEquals(all(line(root, "run"), ".static-turtle-drawing").size, 0, "the covered result is not on the page")

        pageInfo.interactions.setStateFromUserInteraction(guess, "eine Linie", UpdateImportance.MAJOR)
        assert(!start.disabled)
        assert(!line(root, "guess").hasAttribute("inert"), "until the run, the prediction can change")
        click(start)

        assert(pageInfo.interactions.currentValue(run))
        assertEquals(all(line(root, "run"), ".static-turtle-drawing").size, 1)
        assertEquals(all(root, ".predict-run__cover").size, 0)
        assert(one(root, ".predict-run__prediction").textContent.contains("eine Linie"))
        assert(line(root, "guess").hasAttribute("inert"), "the prediction's line can no longer be used")
        assert(!line(root, "run").hasAttribute("inert"))
        assertEquals(all(line(root, "run"), "[data-row='history']").size, 0, "a run is not taken back")
      }
    }
  }

  test("another person's run shows its result and offers no run, and does not show the page's own prediction") {
    inOpenWorkbook(guess, run) {
      pageInfo.interactions.setStateFromUserInteraction(guess, "meine", UpdateImportance.MAJOR)
      mounted(div(AnswerPreview.of(pageInfo, run, false, InteractionHistory.empty(run.interactionFormat), editable = false).toSeq)) { root =>
        assertEquals((all(root, "button.button-labeled").size, all(root, ".static-turtle-drawing").size), (0, 0))
        assert(!root.textContent.contains("meine"))
      }
    }
  }
}
