package it.evadid.evacuation.evacuationFlow.graphic.drawer.instances.stated

import it.evadid.core.datastructures.color.RGBColor
import it.evadid.evacuation.evacuationFlow.algorithm.events.traits.PersonEvent
import it.evadid.evacuation.evacuationFlow.algorithm.routing.CapacityInformation
import it.evadid.evacuation.evacuationFlow.graphic.drawer.traits.{EdgeDrawer, StatedEdgeDrawer}
import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaGraphTypes.EvaEdge
import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaPerson
import it.evadid.evacuation.shared.traits.graphic.EvaCanvas

case class EdgeUtilizationDrawer(canvas: EvaCanvas[?]) extends StatedEdgeDrawer {

  override def drawEdges(curSimulationTime: Long, edgeInformation: Map[EvaEdge, CapacityInformation], lastEvents: Map[EvaPerson, PersonEvent]): Unit = if (edgeInformation.keys.nonEmpty) {
    val edges = edgeInformation.keys
    val width = EdgeDrawer.widths(edges)

    edges.foreach(edge => {

      val percent: Double = edgeInformation(edge).onPosition.size * 1.0 / edgeInformation(edge).maxCapacity

      val utilizationColor = RGBColor.getColorGradientRGB(canvas.palette.emptyEdge, canvas.palette.fullEdge, percent, false)

      canvas.setStrokeColor(utilizationColor)
      canvas.drawLine(edge.start.pos.x, edge.start.pos.y, edge.dest.pos.x, edge.dest.pos.y, width(edge))
    })
  }


}
