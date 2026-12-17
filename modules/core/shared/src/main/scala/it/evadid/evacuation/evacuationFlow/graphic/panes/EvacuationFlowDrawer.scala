package it.evadid.evacuation.evacuationFlow.graphic.panes


import it.evadid.evacuation.evacuationFlow.graphic.drawer.instances.standard.{InitPersonsNodeDrawer, StandardEdgeDrawer}
import it.evadid.evacuation.evacuationFlow.graphic.drawer.traits.{EdgeDrawer, NodeDrawer}
import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaGraphTypes.EvaGraph
import it.evadid.evacuation.shared.traits.graphic.EvaCanvas

class EvacuationFlowDrawer(canvas: EvaCanvas[?], nodeDrawer: NodeDrawer, edgeDrawer: EdgeDrawer) {

  def visualizeGraph(graph: EvaGraph): Unit = {
    edgeDrawer.drawEdges(graph.edges)
    nodeDrawer.drawNodes(graph.nodes)
  }
}

object EvacuationFlowDrawer {

  def getStandardDrawer(canvas: EvaCanvas[?]): EvacuationFlowDrawer =
    new EvacuationFlowDrawer(canvas, new InitPersonsNodeDrawer(canvas), new StandardEdgeDrawer(canvas))

}
