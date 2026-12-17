package it.evadid.workbook.abstractions.grading

import it.evadid.core.datastructures.language.WorkbookContent
import it.evadid.workbook.abstractions.{ExecutionContextInformation, InteractionFormat}
import it.evadid.workbook.history.{InteractionHistory, InteractionState}
import it.evadid.workbook.sync.UpdateImportance

import java.time.Instant
import scala.concurrent.Future

/** The answers a history recorded for an interaction, as graders that read the history see them
  * ([[WorkbookInteractionGrader.readsHistory]]): the learner's answer events, changes and restorations, in time order.
  */
final case class GradingHistory[T](answers: Seq[InteractionState[T]]) {
  /** Whether `graded` or a recorded answer satisfies `condition`: the graded answer counts as recorded, also when it is
    * graded without its history (a review of a submitted answer alone).
    */
  def exists(graded: T, condition: T => Boolean): Boolean = condition(graded) || answers.exists(answer => condition(answer.value))
}

object GradingHistory {
  /** No answers besides the graded one: grading without a history. */
  def none[T]: GradingHistory[T] = GradingHistory(Nil)

  /** The answers the learner gave in `history`, in time order ([[InteractionHistory.order]]): DEFAULT answers are the
    * exercise's, which a cleanup removes once the learner answered.
    */
  def of[F <: InteractionFormat](history: InteractionHistory[F]): GradingHistory[InteractionFormat.State[F]] =
    GradingHistory(history.answerEvents.toSeq.filter(_.updateImportance != UpdateImportance.DEFAULT).sortBy(InteractionHistory.order)
      .map(event => InteractionState(event.newState, event.updateImportance, event.timestamp)))
}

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
    handleGrading(state, GradingHistory.none[T], contextInformation)

  final override protected def handleGrading(state: T, history: GradingHistory[T],
      contextInformation: ExecutionContextInformation): Future[GradingResult[T, Unit]] = Future {
    val total = conditions.size
    val met = conditions.count(history.exists(state, _))
    val status = if met == total then GradingStatus.Correct else if met == 0 then GradingStatus.Incorrect else GradingStatus.PartiallyCorrect
    GradingResult[T, Unit](this, state, status, feedback(met, total), None, Instant.now())
  }(using contextInformation.futureExecutionContext)
}
