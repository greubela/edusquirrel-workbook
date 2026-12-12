package it.evadid.workbook.interactions.programming.findLine

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import upickle.default.ReadWriter

/** A statement a student chose: the one starting on `line` (1-based) of the program as written in `language`
  * ([[WrittenStatements]]).
  */
final case class ChosenStatement(language: ProgrammingLanguage, line: Int) derives ReadWriter

/** The answer of a [[FindLineProgrammingExercise]]: the chosen statement, none before the first click. */
final case class FindLineAnswer(chosen: Option[ChosenStatement]) derives ReadWriter

object FindLineAnswer {
  val empty: FindLineAnswer = FindLineAnswer(None)
}
