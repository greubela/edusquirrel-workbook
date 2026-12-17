package it.evadid.workbook.interactions.emailSimulator

import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackEntity}
import it.evadid.workbook.abstractions.grading.*
import upickle.default.ReadWriter

import java.time.Instant
import scala.concurrent.Future

/** The learner's check of the sorting: every exercise message must lie in its expected folder. */
case class MailSortingGrader() extends WorkbookInteractionGrader[MailboxState, MailboxGradingInfo] derives ReadWriter {
  def persistedType: String = MailSortingGrader.codec.persistedType

  override val importance = GradingImportance.REQUIRED_TEST
  override val runningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY
  override val gradingEntity = FeedbackEntity.TestEntity

  override protected def handleGrading(state: MailboxState, context: ExecutionContextInformation): Future[GradingResult[MailboxState, MailboxGradingInfo]] =
    Future.successful(GradingResult(this, state, MailSortingGrader.status(state.sortingResult), None, Some(state.gradingInfo), Instant.now()))
}

object MailSortingGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[MailSortingGrader] = WorkbookInteractionGrader.codec("MailSortingGrader")

  def status(result: MailSortingResult): GradingStatus =
    if (result.passed) GradingStatus.Correct
    else if (result.correct == 0) GradingStatus.Incorrect
    else GradingStatus.PartiallyCorrect
}

/** Optional: no link was followed without checking its real destination first (see [[MailboxState.uncheckedLinkClicks]]). */
case class MailLinkCheckGrader() extends WorkbookInteractionGrader[MailboxState, MailboxGradingInfo] derives ReadWriter {
  def persistedType: String = MailLinkCheckGrader.codec.persistedType

  override val importance = GradingImportance.OPTIONAL_TEST
  override val runningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY
  override val gradingEntity = FeedbackEntity.TestEntity

  override protected def handleGrading(state: MailboxState, context: ExecutionContextInformation): Future[GradingResult[MailboxState, MailboxGradingInfo]] =
    Future.successful(GradingResult(this, state, if (state.uncheckedLinkClicks.isEmpty) GradingStatus.Correct else GradingStatus.Incorrect,
      None, Some(state.gradingInfo), Instant.now()))
}

object MailLinkCheckGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[MailLinkCheckGrader] = WorkbookInteractionGrader.codec("MailLinkCheckGrader")
}
