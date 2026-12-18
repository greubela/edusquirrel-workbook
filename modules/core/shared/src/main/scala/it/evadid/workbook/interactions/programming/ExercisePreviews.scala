package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.WorkbookContent.DerivedContent
import upickle.default.*
import upickle.implicits.key

/** What a programming exercise shows of its answer: in its workbook line beside the program card, which it always shows
  * (Eva opens from it), and in Eva's side panel. [[ProgrammingExercise.overviewPreviews]] and
  * [[ProgrammingExercise.sidePreviews]] resolve them.
  */
enum ExercisePreviews derives ReadWriter {
  /** Derived from the exercise ([[ProgrammingExercise.previewsFromGraders]]). */
  @key("FromGraders") case FromGraders
  /** Exactly these contents, in order. */
  @key("Listed") case Listed(overview: Seq[DerivedContent], side: Seq[DerivedContent])
}
