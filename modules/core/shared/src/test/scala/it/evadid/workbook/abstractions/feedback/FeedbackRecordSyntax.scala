package it.evadid.workbook.abstractions.feedback

import it.evadid.core.util.error.FailureCause

/** How specs read a record: its value (the result, or the parts that arrived) and how it ended, a failure by its detail. */
object FeedbackRecordSyntax {
  enum Ended {
    case Completed, Stopped
    case Failed(detail: String)
  }

  def endedOf(outcome: FeedbackOutcome[?]): Ended = outcome match {
    case FeedbackOutcome.Completed(_) => Ended.Completed
    case FeedbackOutcome.Stopped(_) => Ended.Stopped
    case FeedbackOutcome.Failed(failure, _) => Ended.Failed(failure.detail)
  }

  /** The outcome that ended as `ended` with `value`, a failure caused internally. */
  def outcomeOf[A](ended: Ended, value: A): FeedbackOutcome[A] = ended match {
    case Ended.Completed => FeedbackOutcome.Completed(value)
    case Ended.Stopped => FeedbackOutcome.Stopped(Some(value))
    case Ended.Failed(detail) => FeedbackOutcome.Failed(FeedbackFailure(FailureCause.Internal, detail), Some(value))
  }

  extension [A](record: FeedbackRecord[A]) {
    def value: A = record.outcome.arrived.get

    def ended: Ended = endedOf(record.outcome)
  }

  extension [A](state: FeedbackState[A]) {
    /** The value of an ended or the parts of a running feedback. */
    def shown: Option[A] = state match {
      case FeedbackState.Running(partial, _) => partial
      case FeedbackState.Ended(outcome, _) => outcome.arrived
      case _ => None
    }

    def ended: Option[Ended] = state match {
      case FeedbackState.Ended(outcome, _) => Some(endedOf(outcome))
      case _ => None
    }
  }
}
