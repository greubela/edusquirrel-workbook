package it.evadid.workbook.abstractions.scaffolding

import it.evadid.workbook.abstractions.grading.GradingResult
import it.evadid.workbook.history.InteractionState
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.abstractions.ExecutionContextInformation

import scala.concurrent.Future
import scala.util.control.NonFatal

import it.evadid.workbook.abstractions.*

/** What the history recorded for an answer that a hint is about: the latest answer and the results graded for it. */
final case class ScaffoldingEvidence[T, GA](latestAnswer: Option[InteractionState[T]], gradings: Seq[GradingResult[T, GA]])

object ScaffoldingEvidence {
  /** Reads the evidence of the current history; scaffolders read it again to notice changes during preparation. */
  type Reader[T, GA] = () => ScaffoldingEvidence[T, GA]

  def none[T, GA]: Reader[T, GA] = () => ScaffoldingEvidence(None, Nil)
}

/** Writes hints about answers; a hint that cannot be written fails its future, its cause stated where it arose
  * ([[it.evadid.core.util.error.SerializedException.failed]]).
  */
trait WorkbookInteractionScaffolder[T, GA, SA] {

  /** [[handleFeedbackGeneration]], which fails its future instead of throwing. */
  def generateFeedbackSafe(state: T, evidence: ScaffoldingEvidence.Reader[T, GA], contextInformation: ExecutionContextInformation): Future[Hint[SA]] =
    try handleFeedbackGeneration(state, evidence, contextInformation)
    catch {
      // A stack overflow from the student's program fails this hint, not the session; other fatal errors propagate.
      case err@(NonFatal(_) | _: StackOverflowError) => Future.failed(err)
    }

  /** Who the scaffolder is; its hints are recorded under it ([[it.evadid.workbook.abstractions.feedback.FeedbackSource.Hint]]). */
  def scaffoldingEntity: FeedbackEntity

  def handleFeedbackGeneration(currentState: T, evidence: ScaffoldingEvidence.Reader[T, GA], contextInformation: ExecutionContextInformation): Future[Hint[SA]]
}
