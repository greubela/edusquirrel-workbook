package it.evadid.workbook.reports

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackState}
import it.evadid.workbook.abstractions.scaffolding.Hint

import java.time.Instant

/** A scaffolder's hint status on the current answer, shared by every feedback view, and the hints it gave the task, on
  * any answer, oldest first (`hints`; hints belong to the task and stay when the answer changes). A scaffolder giving its
  * hints step by step has `total` steps.
  */
final case class ScaffoldingReport(state: FeedbackState[Hint[?]], hints: Seq[ScaffoldingReport.Given] = Nil, total: Option[Int] = None) {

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
  /** Whether the scaffolder gives its hints step by step ([[it.evadid.workbook.abstractions.scaffolding.WorkbookInteractionScaffolder.hintSteps]]). */
  def stepwise: Boolean = total.nonEmpty
  /** Whether another hint can be asked for: always, except of a scaffolder that gave all its steps. */
  def more: Boolean = total.forall(hints.size < _)
  /** The latest hint the scaffolder gave the task, on any answer. */
  def latest: Option[ScaffoldingReport.Given] = hints.lastOption
}

object ScaffoldingReport {
  /** A hint given to the task: its text, whether the LLM wrote it, and when. */
  final case class Given(text: LanguageMap[HumanLanguage], writtenByLlm: Boolean, at: Instant)

  enum Status {
    case NotRequested, Pending, Error, Ready
  }
}
