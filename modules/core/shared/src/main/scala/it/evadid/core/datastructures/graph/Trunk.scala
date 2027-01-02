package it.evadid.core.datastructures.graph

/** The first part of an edge: shared by the edges that leave the same port, or the edge's own. */
private[graph] enum Trunk {
  case Shared(port: String)
  case Own(edge: String)
}

private[graph] object Trunk {
  /** The trunk of `edge`, which starts at `end`, the box `node` or one of its ports. */
  def of(edge: ElkEdge, end: String, node: String): Trunk = if end == node then Own(edge.id) else Shared(end)
}
