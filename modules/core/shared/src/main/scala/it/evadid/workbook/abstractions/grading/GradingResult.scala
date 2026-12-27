package it.evadid.workbook.abstractions.grading

import it.evadid.workbook.abstractions.feedback.{FeedbackFailure, FeedbackOutcome, FeedbackRecord, FeedbackState}
import it.evadid.workbook.elements.WorkbookContent

import java.time.Instant

/** What is known about one grader's assessment of an answer ([[FeedbackState]]), with the grader and the answer it was
  * resolved against: a history refers to both ([[it.evadid.workbook.history.InteractionHistory.gradingForState]]).
  */
final case class GradingResult[T, GA](grader: WorkbookInteractionGrader[T, GA], gradedState: T, state: FeedbackState[Assessment[GA]]) {
  def assessment: Option[Assessment[GA]] = state match {
    case FeedbackState.Ended(FeedbackOutcome.Completed(assessment), _) => Some(assessment)
    case _ => None
  }

  def verdict: Option[Verdict] = assessment.map(_.verdict)

  def isCorrect: Boolean = verdict.contains(Verdict.Correct)

  def feedbackInformation: Option[WorkbookContent] = assessment.flatMap(_.feedback)

  def additionalData: Option[GA] = assessment.flatMap(_.data)

  /** Why the grader gave no assessment, where it failed. */
  def failure: Option[FeedbackFailure] = state match {
    case FeedbackState.Ended(FeedbackOutcome.Failed(failure, _), _) => Some(failure)
    case _ => None
  }

  /** Requested or running, without an outcome yet. */
  def pending: Boolean = state match {
    case FeedbackState.Requested(_) | FeedbackState.Running(_, _) => true
    case _ => false
  }

  def ended: Boolean = state.isInstanceOf[FeedbackState.Ended[?]]

  /** Whether a forced request grades again: nothing was asked yet, or the grader gave no assessment
    * ([[FeedbackOutcome.shouldRetry]]).
    */
  def shouldRetry: Boolean = state match {
    case FeedbackState.NotRequested => true
    case FeedbackState.Ended(outcome, _) => outcome.shouldRetry
    case _ => false
  }

  /** When it was requested, or when it ended. */
  def time: Option[Instant] = state match {
    case FeedbackState.NotRequested => None
    case FeedbackState.Requested(since) => Some(since)
    case FeedbackState.Running(_, since) => Some(since)
    case FeedbackState.Ended(_, at) => Some(at)
  }

  /** Of this and `other`, results of one grader for one answer, the one that stands for it: an ended one beats one
    * without an outcome; of two ended ones, the rule of recorded feedback ([[FeedbackRecord.preferred]]); otherwise the
    * later one.
    */
  def merge(other: GradingResult[T, GA]): GradingResult[T, GA] = {
    require(grader.key == other.grader.key && gradedState == other.gradedState, "Only results for the same grader and state can be merged.")
    (state, other.state) match {
      case (FeedbackState.Ended(first, firstAt), FeedbackState.Ended(second, secondAt)) =>
        FeedbackOutcome.preferred(Seq(first -> firstAt, second -> secondAt), _.withTranslationsOf(_))
          .fold(this)((winner, outcome) => copy(state = FeedbackState.Ended(outcome, if winner == 0 then firstAt else secondAt)))
      case (FeedbackState.Ended(_, _), _) => this
      case (_, FeedbackState.Ended(_, _)) => other
      case _ => if other.time.exists(otherTime => time.forall(otherTime.isAfter)) then other else this
    }
  }
}

object GradingResult {
  def notRequested[T, GA](grader: WorkbookInteractionGrader[T, GA], gradedState: T): GradingResult[T, GA] =
    GradingResult(grader, gradedState, FeedbackState.NotRequested)

  def completed[T, GA](grader: WorkbookInteractionGrader[T, GA], gradedState: T, assessment: Assessment[GA],
                          at: Instant = Instant.now()): GradingResult[T, GA] =
    GradingResult(grader, gradedState, FeedbackState.Ended(FeedbackOutcome.Completed(assessment), at))

  /** The result of a grading that ended with `outcome`: its assessment, or why it gave none ([[FeedbackFailure.of]]). */
  def of[T, GA](grader: WorkbookInteractionGrader[T, GA], gradedState: T, outcome: scala.util.Try[Assessment[GA]],
      at: Instant = Instant.now()): GradingResult[T, GA] =
    outcome.fold(error => failed(grader, gradedState, FeedbackFailure.of(error), at), completed(grader, gradedState, _, at))

  def failed[T, GA](grader: WorkbookInteractionGrader[T, GA], gradedState: T, failure: FeedbackFailure,
                       at: Instant = Instant.now()): GradingResult[T, GA] =
    GradingResult(grader, gradedState, FeedbackState.Ended(FeedbackOutcome.Failed(failure, None), at))

}
