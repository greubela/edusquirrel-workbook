package it.evadid.workbook.abstractions.scaffolding

import it.evadid.workbook.abstractions.grading.GradingResult
import it.evadid.workbook.abstractions.feedback.FeedbackRecord
import it.evadid.workbook.history.InteractionState
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.abstractions.ExecutionContextInformation

import scala.concurrent.Future
import scala.util.control.NonFatal

import it.evadid.workbook.abstractions.*

/** What the history recorded that a hint reads: the latest answer, the results graded for the answer the hint is about,
  * and the task's earlier hints, oldest first ([[it.evadid.workbook.history.InteractionHistory.taskHints]]).
  */
final case class ScaffoldingEvidence[T, GA, SA](latestAnswer: Option[InteractionState[T]], gradings: Seq[GradingResult[T, GA]],
    hints: Seq[FeedbackRecord[Hint[SA]]])

object ScaffoldingEvidence {
  /** Reads the evidence of the current history; scaffolders read it again to notice changes during preparation. */
  type Reader[T, GA, SA] = () => ScaffoldingEvidence[T, GA, SA]

  def none[T, GA, SA]: Reader[T, GA, SA] = () => ScaffoldingEvidence(None, Nil, Nil)
}

/** Writes the hints of a task, each for what its request asks ([[HintRequest]]) with the answer current when it is asked;
  * a hint that cannot be written fails its future, its cause stated where it arose
  * ([[it.evadid.core.util.error.SerializedException.failed]]).
  */
trait WorkbookInteractionScaffolder[T, GA, SA] {

  /** [[handleFeedbackGeneration]], which fails its future instead of throwing. */
  def generateFeedbackSafe(state: T, request: HintRequest, evidence: ScaffoldingEvidence.Reader[T, GA, SA],
      contextInformation: ExecutionContextInformation): Future[Hint[SA]] =
    try handleFeedbackGeneration(state, request, evidence, contextInformation)
    catch {
      // A stack overflow from the student's program fails this hint, not the session; other fatal errors propagate.
      case err@(NonFatal(_) | _: StackOverflowError) => Future.failed(err)
    }

  /** Who the scaffolder is; its hints are recorded under it ([[it.evadid.workbook.abstractions.feedback.FeedbackSource.Hint]]). */
  def scaffoldingEntity: FeedbackEntity

  /** Whether it answers the learner's questions ([[HintRequest.Question]]); otherwise it is asked only for hints on the
    * answer.
    */
  def answersQuestions: Boolean = false

  def handleFeedbackGeneration(currentState: T, request: HintRequest, evidence: ScaffoldingEvidence.Reader[T, GA, SA],
      contextInformation: ExecutionContextInformation): Future[Hint[SA]]
}
