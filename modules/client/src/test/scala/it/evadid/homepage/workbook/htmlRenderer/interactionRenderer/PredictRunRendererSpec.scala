package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.homepage.control.analysis.LocalWorker
import it.evadid.homepage.webElements.UiDomSuite
import it.evadid.homepage.workbook.htmlRenderer.AnswerPreview
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.predictRun.HtmlPredictRunRenderer
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.predictRun.{PredictRunInteraction, PredictRunProgress}
import it.evadid.workbook.sync.UpdateImportance
import org.scalajs.dom

import scala.concurrent.Promise
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** Predicting before running: what the run waits for, and what it changes in the line. */
class PredictRunRendererSpec extends UiDomSuite {
  private val guess = TextInteraction(ElementId("guess"))
  private val run = PredictRunInteraction.withTextPrediction(ElementId("run"),
    ProgrammingState.fromRaw("forward(10)", Python, Set(KnownDependencies.turtle)), guess.elementId).copy(prediction = guess)

  test("the result is covered until the program runs after a prediction, which then can no longer be changed") {
    inOpenWorkbookAsync(run) {
      mountedAsync(div(HtmlPredictRunRenderer(LocalWorker.analyzer()).render(pageInfo, run).getDomElement())) { root =>
        def start = one(root, ".predict-run__cover button").asInstanceOf[dom.html.Button]

        def prediction = one(root, ".predict-run__prediction")

        assertEquals(all(root, ".content-line > .element-card-content").size, 3)
        assert(start.disabled, "there is no prediction yet")
        assertEquals(all(root, ".static-turtle-drawing").size, 0, "the covered result is not on the page")

        pageInfo.interactions.setStateFromUserInteraction(guess, "eine Linie", UpdateImportance.MAJOR)
        assert(!start.disabled)
        assert(!prediction.hasAttribute("inert"), "until the run, the prediction can change")
        assertEquals(pageInfo.interactions.currentValue(run), PredictRunProgress.Predicted)
        pageInfo.interactions.setStateFromUserInteraction(guess, "", UpdateImportance.MAJOR)
        assertEquals((start.disabled, pageInfo.interactions.currentValue(run)), (true, PredictRunProgress.Open), "a prediction taken back is none")
        pageInfo.interactions.setStateFromUserInteraction(guess, "eine Linie", UpdateImportance.MAJOR)

        val finished = pageInfo.interactions.answerSignal(run).changes.collect { case PredictRunProgress.ResultGenerated => () }
        val result = Promise[Unit]()
        finished.foreach(_ => result.trySuccess(()))(using unsafeWindowOwner)
        click(start)
        result.future.map { _ =>
          assertEquals(pageInfo.interactions.currentValue(guess), "eine Linie", "the prediction keeps its own answer")
          assertEquals((all(root, ".static-turtle-drawing").size, all(root, ".predict-run__cover").size), (1, 0))
          assert(prediction.hasAttribute("inert"), "the prediction can no longer be changed")
          assertEquals(all(root, "[data-row='history']").size, 0, "a run is not taken back")
        }
      }
    }
  }

  test("another person's run shows its result and offers neither to change nor to run it") {
    inOpenWorkbook(run) {
      pageInfo.interactions.setStateFromUserInteraction(guess, "meine", UpdateImportance.MAJOR)
      mounted(div(AnswerPreview.of(pageInfo, run, PredictRunProgress.Predicted, InteractionHistory.empty(run.interactionFormat), editable = false).toSeq)) { root =>
        assertEquals((all(root, "button.button-labeled").size, all(root, ".static-turtle-drawing").size, all(root, "textarea").size), (0, 0, 0))
        assert(!root.textContent.contains("meine"), "the page's own prediction stays out")
      }
    }
  }
}
