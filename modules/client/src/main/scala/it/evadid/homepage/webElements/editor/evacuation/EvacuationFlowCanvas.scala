package it.evadid.homepage.webElements.editor.evacuation

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.geometry.Point
import it.evadid.evacuation.evacuationFlow.graphic.panes.EvacuationFlowDrawer
import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaGraphModel
import it.evadid.homepage.webElements.editor.evacuation.html.elements.EvaWebCanvas
import it.evadid.evacuation.shared.traits.graphic.{EvaCanvas, EvaMouseListener}
import it.evadid.workbook.interactions.evacuation.{EvacuationFlowBackground, EvacuationFlowScenario}
import org.scalajs.dom

/** The drawing area of a flow scenario, shared by the line's preview, the scenario editor and the scenario player: as
  * large as the scenario's area (canvas pixels, recreated when that changes), with its background image below what
  * `draw` draws whenever `value` changes. Primary clicks reach `onClickAt` in canvas pixels, also where CSS shows the
  * canvas scaled.
  */
object EvacuationFlowCanvas {

  def apply[T](value: Signal[T], scenarioOf: T => EvacuationFlowScenario, draw: (EvaCanvas[?], T) => Unit,
                  onClickAt: Option[Point[Double] => Unit] = None): HtmlElement = {
    val background = value.map(scenarioOf(_).background).distinct.flatMapSwitch(loaded)
    div(cls := "evacuation-flow-canvas-area",
      child <-- value.map(scenarioOf).map(scenario => (scenario.width, scenario.height)).distinct.map((width, height) =>
        canvasOf(width, height, value.combineWith(background), draw, onClickAt)))
  }

  private def canvasOf[T](width: Int, height: Int, value: Signal[(T, Option[(dom.html.Image, Int)])], draw: (EvaCanvas[?], T) => Unit,
                             onClickAt: Option[Point[Double] => Unit]): HtmlElement = {
    val canvas = new EvaWebCanvas(width, height)
    onClickAt.foreach(click => canvas.addMouseListener(new EvaMouseListener {
      override def onMouseEntered(x: Double, y: Double): Unit = ()

      override def onMouseExited(x: Double, y: Double): Unit = ()

      override def onMouseMoved(x: Double, y: Double): Unit = ()

      override def onMouseClicked(x: Double, y: Double, primaryButton: Boolean): Unit = if (primaryButton) click(Point(x, y))
    }))
    foreignHtmlElement(canvas.getCanvasElement).amend(cls := "evacuation-flow-canvas",
      value --> { (current, image) =>
        canvas.clear()
        image.foreach((img, alpha) => canvas.drawLoadedImage(img, 0, 0, width, height, alpha / 255.0))
        draw(canvas, current)
      })
  }

  /** The background's image once the browser decoded it, with its alpha. */
  private def loaded(background: Option[EvacuationFlowBackground]): Signal[Option[(dom.html.Image, Int)]] = background match {
    case None => Val(None)
    case Some(EvacuationFlowBackground(dataUrl, alpha)) =>
      val image = dom.document.createElement("img").asInstanceOf[dom.html.Image]
      val decoded = EventBus[Unit]()
      image.onload = _ => decoded.emit(())
      image.src = dataUrl
      decoded.events.map(_ => Some((image, alpha))).toSignal(None)
  }

  /** The scenario as the original application shows it before the evacuation: routers with their people, exits and
    * connections.
    */
  def drawGraph(canvas: EvaCanvas[?], graph: EvaGraphModel): Unit = EvacuationFlowDrawer.getStandardDrawer(canvas).visualizeGraph(graph)

}
