package it.evadid.workbook.reports

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackState}
import it.evadid.workbook.abstractions.scaffolding.{Hint, WorkbookInteractionScaffolder}

import java.time.Instant

/** A scaffolder's hint status on the current answer, shared by every feedback view, and the hints it gave the task, on
  * any answer, oldest first (`hints`; hints belong to the task and stay when the answer changes), and what kind of
  * scaffolder gives them (`kind`).
  */
final case class ScaffoldingReport(state: FeedbackState[Hint[?]], hints: Seq[ScaffoldingReport.Given] = Nil,
    kind: ScaffoldingReport.Kind = ScaffoldingReport.Kind.Single) {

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
  def more: Boolean = kind match {
    case ScaffoldingReport.Kind.Steps(total) => hints.size < total
    case _ => true
  }
  /** The latest hint the scaffolder gave the task, on any answer. */
  def latest: Option[ScaffoldingReport.Given] = hints.lastOption
}

object ScaffoldingReport {
  /** A hint given to the task: its text, whether the LLM wrote it, when, and whether it was given on the current answer. */
  final case class Given(text: LanguageMap[HumanLanguage], writtenByLlm: Boolean, at: Instant, onCurrentAnswer: Boolean)

  /** How a scaffolder gives its hints: `total` steps one after another
    * ([[it.evadid.workbook.abstractions.scaffolding.WorkbookInteractionScaffolder.hintSteps]]), written by the LLM for the
    * answer, or as one hint of another kind.
    */
  enum Kind {
    case Steps(total: Int)
    case Ai
    case Single
  }

  object Kind {
    def of(scaffolder: WorkbookInteractionScaffolder[?, ?, ?]): Kind = scaffolder.hintSteps match {
      case Some(total) => Steps(total)
      case None if scaffolder.scaffoldingEntity == FeedbackEntity.LlmEntity => Ai
      case None => Single
    }
  }

  enum Status {
    case NotRequested, Pending, Error, Ready
  }
}
