package it.evadid.core.datastructures.graph

/** A method of drawing a graph, interchangeable as all of them take and return an [[ElkGraph]]. */
trait GraphLayout {
  /** `graph` with its nodes placed from the origin on and its edges' courses. The nodes beside each
    * other fit into `maxWidth`, as far as the widest allows; lines passing them may make the drawing wider. An edge
    * from a node to itself gets no course.
    */
  def draw(graph: ElkGraph, maxWidth: Double): ElkGraph
}
