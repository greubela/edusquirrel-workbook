package it.evadid.workbook.reports

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackState}
import it.evadid.workbook.abstractions.scaffolding.Hint

/** Current-answer hint status, shared by every feedback view. */
final case class ScaffoldingReport(state: FeedbackState[Hint[?]]) {

  import ScaffoldingReport.Status

  val status: Status = state match {
    case FeedbackState.NotRequested => Status.NotRequested
    case FeedbackState.Requested(_) | FeedbackState.Running(_, _) => Status.Pending
    case FeedbackState.Ended(FeedbackOutcome.Completed(_), _) => Status.Ready
    case FeedbackState.Ended(_, _) => Status.Error
  }
  private val hint: Option[Hint[?]] = state match {
    case FeedbackState.Ended(FeedbackOutcome.Completed(hint), _) => Some(hint)
    case _ => None
  }
  val feedback: Option[LanguageMap[HumanLanguage]] = hint.map(_.text)
  val isAiHint: Boolean = hint.exists(_.writtenByLlm)
  /** A hint with a fixed text instead of one written by the LLM, e.g. when the LLM found nothing to describe. */
  val isFallbackHint: Boolean = hint.exists(!_.writtenByLlm)
}

object ScaffoldingReport {
  enum Status {
    case NotRequested, Pending, Error, Ready
  }
}
