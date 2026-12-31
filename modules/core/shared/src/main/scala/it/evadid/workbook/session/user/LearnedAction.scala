package it.evadid.workbook.session.user

import upickle.default.*

/** Something the user has done once and so knows how to do; a hint that teaches it stops once it is learned
  * ([[UserConfig.learned]]).
  */
enum LearnedAction derives ReadWriter {
  /** Asked for a check of an answer (the Prüfen button of a task's Test row or tab). */
  case Checked
}
