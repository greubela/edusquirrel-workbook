package it.evadid.workbook.interactions.programming.findLine

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import upickle.default.ReadWriter

/** A statement a student chose in the program as written in `language`, by its `place` (1-based): in Java and Python
  * the line it starts on, in Snap its block's number in document order ([[WrittenStatements]], [[it.evadid.vm.state.snap.SnapBlockMarks]]).
  */
final case class ChosenStatement(language: ProgrammingLanguage, place: Int) derives ReadWriter

/** The answer of a [[FindLineProgrammingExercise]]: the chosen statement, none before the first click. */
final case class FindLineAnswer(chosen: Option[ChosenStatement]) derives ReadWriter

object FindLineAnswer {
  val empty: FindLineAnswer = FindLineAnswer(None)
}
