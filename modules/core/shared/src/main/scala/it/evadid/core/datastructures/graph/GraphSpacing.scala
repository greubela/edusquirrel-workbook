package it.evadid.core.datastructures.graph

/** The distances in a drawing: boxes of a row and lines passing between them keep `gap` apart; lines run `headRoom`
  * straight from a box and into it, and `trackGap` apart where they run sideways between two layers.
  */
final case class GraphSpacing(gap: Double, headRoom: Double, trackGap: Double)
