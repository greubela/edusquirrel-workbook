package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.MessageText
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.control.analysis.ProgramAnalyzer
import it.evadid.core.datastructures.state.Loadable
import it.evadid.vm.execution.ProgramRunRequest
import it.evadid.vm.state.ProgrammingState

/** The drawing of the current program, run as `run` asks, from its static analysis: the shared BeExpression's turtle commands,
  * computed in the worker for every language. Nothing is executed dynamically, so no run is needed. A drawing core
  * cannot show ([[TurtleDrawingScenes]]) is replaced by its problem in the current language (`messages`).
  */
final class StaticTurtleDrawing(source: Signal[ProgrammingState], messages: Signal[MessageText => String],
    analyzer: ProgramAnalyzer = ProgramAnalyzer.shared, run: ProgramRunRequest = ProgramRunRequest())
  extends HtmlAppElement {
  override def getDomElement(): Element = {
    def unavailable(reason: Signal[String]) = p(cls := "static-turtle-drawing__unavailable", role := "status", text <-- reason)

    div(cls := "static-turtle-drawing",
      child <-- analyzer.statusOf(source, run).map {
        case Loadable.Ready(analysis) => analysis.drawing.fold(reason => unavailable(messages.map(_(reason))), commands =>
          TurtleDrawingScenes.drawingScene(commands).fold(problem => unavailable(messages.map(_(problem.text))),
            scene => TurtleJsxGraphRenderer.render(scene, "Turtle drawing",
              messages.map(_(MessageText.Entry(TurtleJsxGraphRenderer.ResetViewLabel))))))
        case failed: Loadable.Failed => unavailable(Val(failed.message))
        case Loadable.Pending => div(cls := "static-turtle-drawing__pending")
      })
  }
}
