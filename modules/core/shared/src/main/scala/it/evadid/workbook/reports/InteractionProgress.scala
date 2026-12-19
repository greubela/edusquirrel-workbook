package it.evadid.workbook.reports

/** How far a learner has got with an interaction ([[InteractionReport.progress]]), ordered from least to most; a task
  * shows [[InteractionProgress.ofTask]] of its interactions.
  */
enum InteractionProgress {
  case NotInteracted, Interacted, CorrectByAi, Correct

  /** Whether the answer counts as correct, by the tests or by an AI's assessment. */
  def correct: Boolean = this == CorrectByAi || this == Correct
}

object InteractionProgress {
  /** A task's progress from its interactions': correct (by an AI where one of them is only that) once all are, else
    * interacted once any is answered, so that a partly solved task does not look untouched; without interactions none.
    */
  def ofTask(progresses: Seq[InteractionProgress]): InteractionProgress = {
    val least = progresses.minByOption(_.ordinal).getOrElse(NotInteracted)
    if least == NotInteracted && progresses.exists(_ != NotInteracted) then Interacted else least
  }
}
