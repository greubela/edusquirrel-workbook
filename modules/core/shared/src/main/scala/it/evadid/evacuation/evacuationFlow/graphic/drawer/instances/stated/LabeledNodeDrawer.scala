package it.evadid.evacuation.evacuationFlow.graphic.drawer.instances.stated

import it.evadid.evacuation.core.datastructures.maps.MultiHashMapList
import it.evadid.core.datastructures.color.RGBColor
import it.evadid.evacuation.evacuationFlow.algorithm.events.traits.PersonEvent
import it.evadid.evacuation.evacuationFlow.graphic.drawer.traits.{NodeDrawer, StatedNodeDrawer}
import it.evadid.evacuation.evacuationFlow.graphic.panes.EvacuationAnimationDrawer
import it.evadid.evacuation.evacuationFlow.model.evagraph.{EvaPerson, Router}
import it.evadid.evacuation.shared.traits.graphic.EvaCanvas

class LabeledNodeDrawer(canvas: EvaCanvas[?]) extends StatedNodeDrawer {


  override def drawNodes(curSimulationTime: Long, nodes: Seq[Router], curState: MultiHashMapList[Router, EvaPerson], safePersons: MultiHashMapList[Router, EvaPerson], lastEvents: Map[EvaPerson, PersonEvent]): Unit = {

    val font = EvacuationAnimationDrawer.defaultFont
    canvas.setFont(font)

    nodes.foreach(node => {

      if (node.isExit) {
        canvas.setColor(RGBColor(0, 128, 0))
        canvas.fillCircle(node.pos.x, node.pos.y, 16)
      } else {
        canvas.setColor(RGBColor(0, 0, 255))
        canvas.fillCircle(node.pos.x, node.pos.y, 10)
      }

      if (curState(node).nonEmpty)
        NodeDrawer.drawLabel(canvas, node, RGBColor(235, 235, 235), RGBColor(0, 0, 0), RGBColor(0, 0, 0), font, curState(node).size.toString)

      if (safePersons(node).nonEmpty)
        NodeDrawer.drawLabel(canvas, node, RGBColor(0, 128, 0), RGBColor(0, 0, 0), RGBColor(255, 255, 255), font, safePersons(node).size.toString)

    })

  }

}