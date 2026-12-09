package it.evadid.workbook.interactions.matching

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGraphic
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import upickle.default.ReadWriter

/** Read-only matching items. Labels identify graphical items for keyboard and screen-reader users. */
enum MatchingContent derives ReadWriter {
  @upickle.implicits.key("Text")
  case Text(label: LanguageMapContentId)
  @upickle.implicits.key("Program")
  case Program(label: LanguageMapContentId, state: ProgrammingState)
  @upickle.implicits.key("Drawing")
  case Drawing(label: LanguageMapContentId, graphic: TurtleGraphic)

  def label: LanguageMapContentId
}
