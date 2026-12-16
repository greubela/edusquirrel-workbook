package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import upickle.default.ReadWriter
import upickle.implicits.key

enum TurtleDrawingPolicy derives ReadWriter {
  @key("Segments") case Segments
  @key("Strokes") case Strokes
  @key("Coverage") case Coverage
}
