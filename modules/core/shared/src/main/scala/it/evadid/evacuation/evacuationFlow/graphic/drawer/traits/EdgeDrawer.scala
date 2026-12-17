package it.evadid.evacuation.evacuationFlow.graphic.drawer.traits

import it.evadid.evacuation.evacuationFlow.model.evagraph.EvaGraphTypes.EvaEdge

trait EdgeDrawer {

  def drawEdges(edges: Seq[EvaEdge]): Unit

  //def drawEdges(curSimulationTime: Long, edges: Seq[EvaEdge], edgeInformation: Map[EvaEdge, CapacityInformation], lastEvents: Map[Person, PersonEvent]): Unit = drawEdges(edges)

}

object EdgeDrawer {

  /** Line widths from 2 to 10 pixels, growing with each connection's capacity among `edges`. */
  def widths(edges: Iterable[EvaEdge]): EvaEdge => Double = {
    val capacities = edges.map(_.content.capacityPerSecond)
    val (min, max) = (capacities.minOption.getOrElse(0.0), capacities.maxOption.getOrElse(0.0))
    edge => if (max <= min) 4.0 else 2.0 + 8.0 * (edge.content.capacityPerSecond - min) / (max - min)
  }

}
