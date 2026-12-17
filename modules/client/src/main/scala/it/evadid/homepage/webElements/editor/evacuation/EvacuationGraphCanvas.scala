package it.evadid.homepage.webElements.editor.evacuation

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.geometry.Point
import it.evadid.evacuation.eva1.graphic.panes.EvacuationGraphDrawer
import it.evadid.evacuation.eva1.model.evagraph.EvaGraphModel
import it.evadid.evacuation.html.elements.EvaWebCanvas
import it.evadid.evacuation.shared.traits.graphic.{EvaCanvas, EvaMouseListener}
import it.evadid.workbook.interactions.evacuation.EvacuationGraphInteraction

/** EVA1's drawing area ([[EvacuationGraphInteraction.width]] × [[EvacuationGraphInteraction.height]] canvas pixels), shared by
  * the line's preview, the scenario editor and the scenario player. It is redrawn by `draw` whenever `value` changes; primary
  * clicks reach `onClickAt` in canvas pixels, also where CSS shows the canvas scaled. */
object EvacuationGraphCanvas {

  def apply[T](value: Signal[T], draw: (EvaCanvas[?], T) => Unit, onClickAt: Option[Point[Double] => Unit] = None): HtmlElement = {
    val canvas = new EvaWebCanvas(EvacuationGraphInteraction.width, EvacuationGraphInteraction.height)
    onClickAt.foreach(click => canvas.addMouseListener(new EvaMouseListener {
      override def onMouseEntered(x: Double, y: Double): Unit = ()

      override def onMouseExited(x: Double, y: Double): Unit = ()

      override def onMouseMoved(x: Double, y: Double): Unit = ()

      override def onMouseClicked(x: Double, y: Double, primaryButton: Boolean): Unit = if (primaryButton) click(Point(x, y))
    }))
    foreignHtmlElement(canvas.getCanvasElement).amend(cls := "evacuation-graph-canvas",
      value --> (current => {
        canvas.clear(); draw(canvas, current)
      }))
  }

  /** The scenario as EVA1 shows it before the evacuation: routers with their people, exits and connections. */
  def drawGraph(canvas: EvaCanvas[?], graph: EvaGraphModel): Unit = EvacuationGraphDrawer.getStandardDrawer(canvas).visualizeGraph(graph)

}
