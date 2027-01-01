package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.homepage.webElements.UiDomSuite
import it.evadid.homepage.workbook.htmlRenderer.{AnswerPreview, HtmlRenderFactory}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.interactions.predictRun.{PredictRunAnswer, PredictRunInteraction, Prediction}
import it.evadid.workbook.sync.UpdateImportance
import org.scalajs.dom

/** Predicting before running: what the run waits for, and what it changes in the line. */
class PredictRunRendererSpec extends UiDomSuite {
  private val run = PredictRunInteraction.withTextPrediction(ElementId("run"), ProgrammingState.fromRaw("forward(10)", Python, Set(KnownDependencies.turtle)))

  test("the result is covered until the program runs after a prediction, which then is only read") {
    inOpenWorkbook(run) {
      mounted(div(HtmlRenderFactory.render(pageInfo, run).getDomElement())) { root =>
        def start = one(root, ".predict-run__cover button").asInstanceOf[dom.html.Button]

        assertEquals(all(root, ".content-line > .element-card-content").size, 3)
        assert(start.disabled, "there is no prediction yet")
        assertEquals(all(root, ".static-turtle-drawing").size, 0, "the covered result is not on the page")

        val field = one(root, ".predict-run__prediction textarea").asInstanceOf[dom.html.TextArea]
        field.value = "eine Linie"
        field.dispatchEvent(new dom.Event("input", new dom.EventInit {
          bubbles = true
        }))
        field.dispatchEvent(new dom.Event("blur"))
        assert(!start.disabled)
        click(start)

        assertEquals(pageInfo.interactions.currentValue(run), PredictRunAnswer(Prediction.Text("eine Linie"), wasRun = true))
        assertEquals((all(root, ".static-turtle-drawing").size, all(root, ".predict-run__cover").size), (1, 0))
        assertEquals(all(root, "textarea").size, 0, "the prediction can no longer be changed")
        assert(one(root, ".predict-run__predicted").textContent.contains("eine Linie"))
        assertEquals(all(root, "[data-row='history']").size, 0, "a run is not taken back")
      }
    }
  }

  test("another person's answer shows their prediction and offers neither to change nor to run it") {
    inOpenWorkbook(run) {
      pageInfo.interactions.setStateFromUserInteraction(run, PredictRunAnswer(Prediction.Text("meine")), UpdateImportance.MAJOR)
      mounted(div(AnswerPreview.of(pageInfo, run, PredictRunAnswer(Prediction.Text("ihre")), InteractionHistory.empty(run.interactionFormat), editable = false).toSeq)) { root =>
        assertEquals((all(root, "button.button-labeled").size, all(root, ".static-turtle-drawing").size, all(root, "textarea").size), (0, 0, 0))
        assert(!root.textContent.contains("meine"), "the page's own prediction stays out")
      }
    }
  }
}
