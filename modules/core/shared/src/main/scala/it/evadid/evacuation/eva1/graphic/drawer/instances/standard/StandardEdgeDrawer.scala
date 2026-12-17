package it.evadid.evacuation.eva1.graphic.drawer.instances.standard

import it.evadid.core.datastructures.color.RGBColor
import it.evadid.evacuation.eva1.graphic.drawer.traits.EdgeDrawer
import it.evadid.evacuation.eva1.model.evagraph.EvaGraphTypes.EvaEdge
import it.evadid.evacuation.shared.traits.graphic.EvaCanvas

class StandardEdgeDrawer(canvas: EvaCanvas[?]) extends EdgeDrawer {

  override def drawEdges(edges: Seq[EvaEdge]): Unit = {
    val width = EdgeDrawer.widths(edges)
    val standardColor = RGBColor(128, 128, 128)
    canvas.setStrokeColor(standardColor)
    canvas.setFillColor(standardColor)
    edges.foreach(edge => canvas.drawLine(edge.start.pos.x, edge.start.pos.y, edge.dest.pos.x, edge.dest.pos.y, width(edge)))
  }

}
