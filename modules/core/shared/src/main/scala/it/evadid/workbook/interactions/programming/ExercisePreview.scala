package it.evadid.workbook.interactions.programming

import upickle.default.*
import upickle.implicits.key

/** What a programming exercise's workbook line shows beside its program card, which it always shows (Eva opens from
  * it); [[ProgrammingExercise.previews]] lists them in order.
  */
enum ExercisePreview derives ReadWriter {
  /** The program's turtle drawing, from its static analysis (no run needed): against the target shape of each
    * recreate-shape grader, or alone when the exercise has none.
    */
  @key("Turtle") case Turtle
  /** The console of the program's run, with Run and Stop: printed output appears only once the program ran. */
  @key("Console") case Console
}
