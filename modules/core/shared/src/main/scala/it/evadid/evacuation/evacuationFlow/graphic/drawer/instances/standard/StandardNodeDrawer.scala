package it.evadid.evacuation.evacuationFlow.graphic.drawer.instances.standard

import it.evadid.evacuation.core.datastructures.maps.MultiHashMapList
import it.evadid.core.datastructures.color.RGBColor
import it.evadid.evacuation.evacuationFlow.algorithm.events.traits.PersonEvent
import it.evadid.evacuation.evacuationFlow.graphic.drawer.traits.{NodeDrawer, StatedNodeDrawer}
import it.evadid.evacuation.evacuationFlow.model.evagraph.{EvaPerson, Router}
import it.evadid.evacuation.shared.traits.graphic.EvaCanvas

class StandardNodeDrawer(canvas: EvaCanvas[?]) extends NodeDrawer with StatedNodeDrawer {

  override def drawNodes(nodes: Seq[Router]): Unit = {
    nodes.foreach(node => {

      if (node.isExit) {
        canvas.setColor(RGBColor(0, 128, 0))
        canvas.fillCircle(node.pos.x, node.pos.y, 16)
        canvas.setColor(RGBColor(0, 255, 0))
        canvas.drawCircle(node.pos.x, node.pos.y, 16)
      } else {
        canvas.setFillColor(RGBColor(0, 0, 0))
        canvas.fillCircle(node.pos.x, node.pos.y, 10)
      }
    })
  }

  override def drawNodes(curSimulationTime: Long, nodes: Seq[Router], curState: MultiHashMapList[Router, EvaPerson], safePersons: MultiHashMapList[Router, EvaPerson], lastEvents: Map[EvaPerson, PersonEvent]): Unit = {
    drawNodes(nodes)
  }
}
