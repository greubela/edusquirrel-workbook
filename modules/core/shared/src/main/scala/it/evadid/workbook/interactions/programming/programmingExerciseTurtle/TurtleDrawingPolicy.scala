package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import upickle.default.ReadWriter

enum TurtleDrawingPolicy derives ReadWriter {
  @upickle.implicits.key("Segments") case Segments
  @upickle.implicits.key("Strokes") case Strokes
  @upickle.implicits.key("Coverage") case Coverage
}
