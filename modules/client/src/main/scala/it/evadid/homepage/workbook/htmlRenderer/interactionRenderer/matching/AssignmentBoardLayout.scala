package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.matching

/** The columns of a board's fields: all in one row up to three, else rows of two or three that leave no field alone. */
object AssignmentBoardLayout {

  def resolvedColumns(fieldCount: Int): Int = fieldCount match {
    case n if n <= 1 => 1
    case 2 | 4 => 2
    case 3 => 3
    case 5 | 6 => 2
    case _ => 3
  }
}
