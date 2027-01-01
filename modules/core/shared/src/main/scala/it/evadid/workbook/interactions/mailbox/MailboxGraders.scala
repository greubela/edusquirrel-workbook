package it.evadid.workbook.interactions.mailbox

import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackEntity}
import it.evadid.workbook.abstractions.grading.*
import upickle.default.ReadWriter
import upickle.implicits.key

import scala.concurrent.Future

/** How many of `total` exercise mails left the inbox (`sorted`) and lie in their expected folder (`correct`). */
case class MailSortingResult(total: Int, sorted: Int, correct: Int) derives ReadWriter {
  def completed: Boolean = total > 0 && sorted == total

  def passed: Boolean = completed && correct == total
}

/** What a mailbox's graders report beside their verdict: the sorting, or how many links were followed unchecked. */
enum MailboxGradingInfo derives ReadWriter {
  @key("sorting") case Sorting(result: MailSortingResult)
  @key("uncheckedLinks") case UncheckedLinks(count: Int)
}

/** The learner's check of the sorting: every one of `mails`, the exercise mails, must lie in its expected folder. */
case class MailSortingGrader(mails: Seq[Mail]) extends WorkbookInteractionGrader[MailboxState, MailboxGradingInfo] derives ReadWriter {
  def persistedName: String = MailSortingGrader.codec.persistedName

  override val importance = GradingImportance.REQUIRED_TEST
  override val runningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY
  override val gradingEntity = FeedbackEntity.TestEntity

  override protected def handleGrading(state: MailboxState, context: ExecutionContextInformation): Future[Assessment[MailboxGradingInfo]] = {
    val result = Mailbox(mails, state).sortingResult
    Future.successful(Assessment(MailSortingGrader.status(result), None, Some(MailboxGradingInfo.Sorting(result))))
  }
}

object MailSortingGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[MailSortingGrader] = WorkbookInteractionGrader.codec("MailSortingGrader")

  def status(result: MailSortingResult): Verdict =
    if (result.passed) Verdict.Correct
    else if (result.correct == 0) Verdict.Incorrect
    else Verdict.PartiallyCorrect
}

/** Optional: no link was ever followed without checking its real destination first ([[MailboxState.uncheckedLinks]]), in
  * the graded answer or an earlier one: taking the answer back does not undo a click.
  */
case class MailLinkCheckGrader() extends WorkbookInteractionGrader[MailboxState, MailboxGradingInfo] derives ReadWriter {
  def persistedName: String = MailLinkCheckGrader.codec.persistedName

  override val importance = GradingImportance.OPTIONAL_TEST
  override val runningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY
  override val gradingEntity = FeedbackEntity.TestEntity

  override def readsHistory: Boolean = true

  override protected def handleGrading(state: MailboxState, context: ExecutionContextInformation): Future[Assessment[MailboxGradingInfo]] =
    handleGrading(state, GradingEvidence.none[MailboxState], context)

  override protected def handleGrading(state: MailboxState, evidence: GradingEvidence[MailboxState],
      context: ExecutionContextInformation): Future[Assessment[MailboxGradingInfo]] = {
    val unchecked = evidence.answersWith(state).flatMap(_.uncheckedLinks).toSet
    Future.successful(Assessment(if unchecked.isEmpty then Verdict.Correct else Verdict.Incorrect, None,
      Some(MailboxGradingInfo.UncheckedLinks(unchecked.size))))
  }
}

object MailLinkCheckGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[MailLinkCheckGrader] = WorkbookInteractionGrader.codec("MailLinkCheckGrader")
}
