package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch

import it.evadid.homepage.control.singletons.PageWorkers
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.MessageText
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.workbook.interactions.programming.forms.ProgramForms
import it.evadid.core.datastructures.state.{Loadable, LoadableSignals}
import it.evadid.vm.execution.ProgramRunRequest
import it.evadid.vm.state.ProgrammingState

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** The drawing of the current program, run as `run` asks ([[ProgramForms.drawing]]), or why it has none in the current language
  * (`messages`). Nothing is executed dynamically, so no run is needed.
  */
final class StaticTurtleDrawing(source: Signal[ProgrammingState], messages: Signal[MessageText => String],
    run: ProgramRunRequest = ProgramRunRequest(), forms: ProgramForms = PageWorkers.programForms)
  extends HtmlAppElement {
  override def getDomElement(): Element = {
    def unavailable(reason: Signal[String]) = p(cls := "static-turtle-drawing__unavailable", role := "status", text <-- reason)

    div(cls := "static-turtle-drawing",
      child <-- LoadableSignals.latestOf(source)(forms.drawing(_, run)).map {
        case Loadable.Ready(drawing) => drawing.fold(reason => unavailable(messages.map(_(reason))), scene =>
          TurtleJsxGraphRenderer.render(scene, "Turtle drawing", messages.map(_(MessageText.Entry(TurtleJsxGraphRenderer.ResetViewLabel)))))
        case failed: Loadable.Failed => unavailable(Val(failed.message))
        case Loadable.Pending => div(cls := "static-turtle-drawing__pending")
      })
  }
}
