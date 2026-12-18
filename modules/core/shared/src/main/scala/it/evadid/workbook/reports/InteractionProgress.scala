package it.evadid.workbook.reports

/** How far a learner has got with an interaction ([[InteractionReport.progress]]), ordered from least to most; a task
  * shows the least progress of its interactions.
  */
enum InteractionProgress {
  case NotInteracted, Interacted, CorrectByAi, Correct
}

object InteractionProgress {
  /** The least progress of several interactions; a group without interactions has none. */
  def least(progresses: Seq[InteractionProgress]): InteractionProgress =
    progresses.minByOption(_.ordinal).getOrElse(NotInteracted)
}
