package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import upickle.default.ReadWriter
import upickle.implicits.key

enum TurtleDrawingPolicy derives ReadWriter {
  @key("Segments") case Segments
  @key("Strokes") case Strokes
  @key("Coverage") case Coverage
  /** Any drawing passes: a free design has no target to compare with, only something must be drawn. */
  @key("AnyDrawing") case AnyDrawing
}
