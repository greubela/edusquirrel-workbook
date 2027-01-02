package it.evadid.core.datastructures.graph

import it.evadid.core.datastructures.geometry.Point

/** Draws with `layout`, turned so that edges run to the right instead of down. The drawing gets as wide as it needs. */
final case class RightwardLayout(layout: GraphLayout) extends GraphLayout {
  override def draw(graph: ElkGraph, maxWidth: Double): ElkGraph = turned(layout.draw(turned(graph), Double.PositiveInfinity))

  private def turned(graph: ElkGraph): ElkGraph = graph.copy(
    children = graph.children.map(node => node.copy(width = node.height, height = node.width, x = node.y, y = node.x)),
    edges = graph.edges.map(edge => edge.copy(section = edge.section.map(_.through(point => Point(point.y, point.x))))))
}
