package it.evadid.homepage.control.info.interaction

/** How far a learner has got with an interaction, as its info strip shows it, ordered from least to most. Its CSS
  * class carries the strip's colour; a section's number in the header shows the least progress of its interactions.
  */
enum InteractionProgress(val cssClass: Option[String]) {
  case NotInteracted extends InteractionProgress(None)
  case Interacted extends InteractionProgress(Some("status-interacted"))
  case CorrectByAi extends InteractionProgress(Some("status-correct-ai"))
  case Correct extends InteractionProgress(Some("status-correct"))
}

object InteractionProgress {
  /** The least progress of several interactions; a group without interactions has none. */
  def least(progresses: Seq[InteractionProgress]): InteractionProgress =
    progresses.minByOption(_.ordinal).getOrElse(NotInteracted)
}
