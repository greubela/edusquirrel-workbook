package it.evadid.evacuation.evacuationFlow.graphic.drawer.instances.standard

import it.evadid.evacuation.core.datastructures.maps.MultiHashMapList
import it.evadid.evacuation.evacuationFlow.algorithm.events.traits.PersonEvent
import it.evadid.evacuation.evacuationFlow.algorithm.routing.CapacityInformation
import it.evadid.evacuation.evacuationFlow.graphic.drawer.traits.StatedPersonDrawer
import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaGraphTypes.EvaEdge
import it.evadid.evacuation.evacuationFlow.model.evagraph.{EvaPerson, Router}
import it.evadid.evacuation.shared.traits.graphic.EvaCanvas

class StandardPersonDrawer(evaCanvas: EvaCanvas[?]) extends StatedPersonDrawer {


  override def drawPersonsOnNodes(curSimulationTime: Long, curState: MultiHashMapList[Router, EvaPerson], lastEvents: Map[EvaPerson, PersonEvent]): Unit = {
  }

  override def drawPersonOnEdges(curSimulationTime: Long, curState: Map[EvaEdge, CapacityInformation], lastEvents: Map[EvaPerson, PersonEvent]): Unit = {


    curState.keys.foreach(edge => {
      val persons = curState(edge)

      persons.onPosition.foreach(person => {
        val timeDiff = curSimulationTime - lastEvents(person).eventStartTimestamp
        val percentFinished = (timeDiff * 1.0) / edge.content.delayInMs

        val pos = edge.start.pos.between(edge.dest.pos, percentFinished)
        evaCanvas.setFillColor(standardPersonColor(person))
        evaCanvas.fillCircle(pos.x, pos.y, 6)

      })

    })


  }
}
