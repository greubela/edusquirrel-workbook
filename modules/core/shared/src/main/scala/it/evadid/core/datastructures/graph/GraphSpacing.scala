package it.evadid.core.datastructures.graph

/** The distances in a drawing: boxes of a row keep `gap` apart, lines passing between them at least half of it from
  * a box; lines run `headRoom` straight from a box and into it, and `trackGap` apart where they run sideways between two layers.
  */
final case class GraphSpacing(gap: Double, headRoom: Double, trackGap: Double)
