package it.evadid.homepage.control.info.interaction

import it.evadid.workbook.reports.InteractionProgress

/** The CSS class that carries the colour of a progress in info strips and task points. */
object ProgressStyle {
  extension (progress: InteractionProgress) def cssClass: Option[String] = progress match {
    case InteractionProgress.NotInteracted => None
    case InteractionProgress.Interacted => Some("status-interacted")
    case InteractionProgress.CorrectByAi => Some("status-correct-ai")
    case InteractionProgress.Correct => Some("status-correct")
  }
}
