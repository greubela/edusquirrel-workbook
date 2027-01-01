package it.evadid.core.datastructures.graph

/** A method of drawing a graph, interchangeable as all of them take and return an [[ElkGraph]]. */
trait GraphLayout {
  /** `graph` with its nodes placed from the origin on and its edges' courses, at most `maxWidth` wide as far as the
    * widest node allows. An edge from a node to itself gets no course.
    */
  def draw(graph: ElkGraph, maxWidth: Double): ElkGraph
}
