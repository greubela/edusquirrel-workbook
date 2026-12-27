package it.evadid.workbook.reports

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackState}
import it.evadid.workbook.abstractions.scaffolding.Hint

/** Current-answer hint status, shared by every feedback view; of a scaffolder giving its hints step by step also the
  * hints it gave the task ([[ScaffoldingReport.Steps]]).
  */
final case class ScaffoldingReport(state: FeedbackState[Hint[?]], steps: Option[ScaffoldingReport.Steps] = None) {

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
  /** A hint with a fixed text instead of one written by the LLM, e.g. when the LLM found nothing to describe; not one the
    * author wrote for the task ([[FeedbackEntity.AuthoredEntity]]).
    */
  val isFallbackHint: Boolean = hint.exists(hint => !hint.writtenByLlm && hint.author != FeedbackEntity.AuthoredEntity)
  /** Whether another hint can be asked for: always, except of a scaffolder that gave all its steps. */
  def more: Boolean = steps.forall(_.more)
}

object ScaffoldingReport {
  /** The hints a scaffolder giving its hints step by step gave the task, oldest first, of its `total`
    * ([[it.evadid.workbook.abstractions.scaffolding.WorkbookInteractionScaffolder.hintSteps]]).
    */
  final case class Steps(shown: Seq[LanguageMap[HumanLanguage]], total: Int) {
    def more: Boolean = shown.size < total
  }

  enum Status {
    case NotRequested, Pending, Error, Ready
  }
}
