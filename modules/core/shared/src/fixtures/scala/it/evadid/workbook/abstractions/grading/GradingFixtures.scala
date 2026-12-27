package it.evadid.workbook.abstractions.grading

import it.evadid.core.util.error.FailureCause
import it.evadid.workbook.abstractions.feedback.{FeedbackFailure, FeedbackOutcome, FeedbackState}
import it.evadid.workbook.elements.WorkbookContent

import java.time.Instant

/** Grading states for tests: what is known about a grader's assessment of an answer. */
object GradingFixtures {
  val NotRequested: FeedbackState[Nothing] = FeedbackState.NotRequested

  def pending(since: Instant = Instant.EPOCH): FeedbackState[Nothing] = FeedbackState.Requested(since)

  def failed(detail: String = "failure", at: Instant = Instant.EPOCH): FeedbackState[Nothing] =
    FeedbackState.Ended(FeedbackOutcome.Failed(FeedbackFailure(FailureCause.Internal, detail), None), at)

  def assessed[GA](verdict: Verdict, at: Instant = Instant.EPOCH, feedback: Option[WorkbookContent] = None,
      data: Option[GA] = None): FeedbackState[Assessment[GA]] =
    FeedbackState.Ended(FeedbackOutcome.Completed(Assessment(verdict, feedback, data)), at)
}
