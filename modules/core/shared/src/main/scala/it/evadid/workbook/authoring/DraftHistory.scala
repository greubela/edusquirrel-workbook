package it.evadid.workbook.authoring

/** The editor's undo and redo (design W8): the drafts before and after the present one. Recording a change forgets
  * the redo steps; at most [[Limit]] steps are kept back.
  */
final case class DraftHistory(present: WorkbookDraft, past: List[WorkbookDraft] = Nil, future: List[WorkbookDraft] = Nil) {

  /** `next` as the present draft; the same draft records nothing. */
  def record(next: WorkbookDraft): DraftHistory =
    if next == present then this else DraftHistory(next, (present :: past).take(DraftHistory.Limit), Nil)

  def canUndo: Boolean = past.nonEmpty

  def canRedo: Boolean = future.nonEmpty

  def undo: DraftHistory = past match {
    case previous :: rest => DraftHistory(previous, rest, present :: future)
    case Nil => this
  }

  def redo: DraftHistory = future match {
    case next :: rest => DraftHistory(next, present :: past, rest)
    case Nil => this
  }
}

object DraftHistory {
  val Limit = 100
}
