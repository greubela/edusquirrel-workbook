package it.evadid.workbook.interactions.programming

import upickle.default.*

/** What a programming exercise's workbook line shows beside its program card, which it always shows (Eva opens from
  * it); [[ProgrammingExercise.previews]] lists them in order.
  */
enum ExercisePreview derives ReadWriter {
  /** The program's turtle drawing, from its static analysis: no run needed. */
  @upickle.implicits.key("TurtleDrawing") case TurtleDrawing
  /** The drawing against the shape of each recreate-shape grader. */
  @upickle.implicits.key("ShapeComparison") case ShapeComparison
  /** The console of the program's run, with Run and Stop: printed output appears only once the program ran. */
  @upickle.implicits.key("Console") case Console
}
