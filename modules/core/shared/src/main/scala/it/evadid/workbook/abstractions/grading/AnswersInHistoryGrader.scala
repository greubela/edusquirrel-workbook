package it.evadid.workbook.abstractions.grading

import it.evadid.core.datastructures.language.WorkbookContent
import it.evadid.workbook.abstractions.ExecutionContextInformation

import java.time.Instant
import scala.concurrent.Future

/** Grades "was there an answer in the history that …": each of its `conditions` is met when the graded answer or an
  * answer the history recorded satisfies it. Correct when every condition is met, partially correct when some are,
  * incorrect when none is. Its result depends on the history, not only on the graded answer, so a grading request
  * grades it again even where a result is recorded ([[readsHistory]]).
  *
  * The answer then holds only the raw data (a slideshow's shown slide), and what was done over time is read from the
  * history, e.g. [[it.evadid.workbook.interactions.slideshow.SlideshowGrader]]: every slide was shown at some time.
  */
trait AnswersInHistoryGrader[T] extends WorkbookInteractionGrader[T, Unit] {
  /** The conditions, each to be met by some recorded answer. */
  protected def conditions: Seq[T => Boolean]

  /** The feedback for `met` of `total` conditions met. */
  protected def feedback(met: Int, total: Int): Option[WorkbookContent]

  final override def readsHistory: Boolean = true

  final override protected def handleGrading(state: T, contextInformation: ExecutionContextInformation): Future[GradingResult[T, Unit]] =
    handleGrading(state, GradingEvidence.none[T], contextInformation)

  final override protected def handleGrading(state: T, evidence: GradingEvidence[T],
      contextInformation: ExecutionContextInformation): Future[GradingResult[T, Unit]] = Future {
    val total = conditions.size
    val met = conditions.count(evidence.exists(state, _))
    val status = if met == total then GradingStatus.Correct else if met == 0 then GradingStatus.Incorrect else GradingStatus.PartiallyCorrect
    GradingResult[T, Unit](this, state, status, feedback(met, total), None, Instant.now())
  }(using contextInformation.futureExecutionContext)
}
