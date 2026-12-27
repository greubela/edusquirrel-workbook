package it.evadid.workbook.interactions.mailbox

import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackEntity}
import it.evadid.workbook.abstractions.grading.*
import upickle.default.ReadWriter

import scala.concurrent.Future

/** The learner's check of the sorting: every exercise message must lie in its expected folder. */
case class MailSortingGrader() extends WorkbookInteractionGrader[MailboxState, MailboxGradingInfo] derives ReadWriter {
  def persistedName: String = MailSortingGrader.codec.persistedName

  override val importance = GradingImportance.REQUIRED_TEST
  override val runningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY
  override val gradingEntity = FeedbackEntity.TestEntity

  override protected def handleGrading(state: MailboxState, context: ExecutionContextInformation): Future[Assessment[MailboxGradingInfo]] =
    Future.successful(Assessment(MailSortingGrader.status(state.sortingResult), None, Some(state.gradingInfo)))
}

object MailSortingGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[MailSortingGrader] = WorkbookInteractionGrader.codec("MailSortingGrader")

  def status(result: MailSortingResult): Verdict =
    if (result.passed) Verdict.Correct
    else if (result.correct == 0) Verdict.Incorrect
    else Verdict.PartiallyCorrect
}

/** Optional: no link was followed without checking its real destination first (see [[MailboxState.uncheckedLinkClicks]]). */
case class MailLinkCheckGrader() extends WorkbookInteractionGrader[MailboxState, MailboxGradingInfo] derives ReadWriter {
  def persistedName: String = MailLinkCheckGrader.codec.persistedName

  override val importance = GradingImportance.OPTIONAL_TEST
  override val runningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY
  override val gradingEntity = FeedbackEntity.TestEntity

  override protected def handleGrading(state: MailboxState, context: ExecutionContextInformation): Future[Assessment[MailboxGradingInfo]] =
    Future.successful(Assessment(if (state.uncheckedLinkClicks.isEmpty) Verdict.Correct else Verdict.Incorrect,
      None, Some(state.gradingInfo)))
}

object MailLinkCheckGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[MailLinkCheckGrader] = WorkbookInteractionGrader.codec("MailLinkCheckGrader")
}
