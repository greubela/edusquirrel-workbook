package it.evadid.workbook.abstractions.grading

/** The one rule for free answers checked against listed spellings (table cells, checked texts): an answer is accepted
  * when it equals one of them, ignoring surrounding whitespace; letter case counts.
  */
object AcceptedAnswers {
  def accepts(expected: Seq[String], value: String): Boolean = expected.exists(_.trim == value.trim)
}
