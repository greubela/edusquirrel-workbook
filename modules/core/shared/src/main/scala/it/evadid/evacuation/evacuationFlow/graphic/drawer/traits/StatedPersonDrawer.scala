package it.evadid.evacuation.evacuationFlow.graphic.drawer.traits

import it.evadid.evacuation.core.datastructures.maps.MultiHashMapList
import it.evadid.core.datastructures.color.RGBColor
import it.evadid.evacuation.evacuationFlow.algorithm.events.traits.PersonEvent
import it.evadid.evacuation.evacuationFlow.algorithm.routing.CapacityInformation
import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaGraphTypes.EvaEdge
import it.evadid.evacuation.evacuationFlow.model.evagraph.{EvaPerson, Router}

import scala.util.Random

trait StatedPersonDrawer {

  def drawPersonsOnNodes(curSimulationTime: Long, curState: MultiHashMapList[Router, EvaPerson], lastEvents: Map[EvaPerson, PersonEvent]): Unit

  def drawPersonOnEdges(curSimulationTime: Long, curState: Map[EvaEdge, CapacityInformation], lastEvents: Map[EvaPerson, PersonEvent]): Unit

  def standardPersonColor(person: EvaPerson): RGBColor = {
    val ran = new Random(person.seed)
    RGBColor(ran.nextInt(255), ran.nextInt(255), ran.nextInt(255), 255)
    //HSBColor(ran.nextDouble(), ran.nextDouble(), ran.nextDouble()*0.25+0.75).toRGB
  }


}
