package it.evadid.workbook.abstractions.grading

import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.abstractions.annotation.AnnotationReader
import it.evadid.workbook.history.{InteractionHistory, InteractionState}
import it.evadid.workbook.sync.UpdateImportance

/** What a grader reads besides the graded answer: the answers its history recorded (`answers`, which only graders that
  * read the history use, [[WorkbookInteractionGrader.readsHistory]]: the learner's answer events, changes and
  * restorations, in time order) and the graded answer's annotations (`annotations`): a grader asks for the annotation it
  * grades, e.g. a unit-test run, which is generated where none answers the request yet. Without `annotations` (grading
  * outside a session), a grader generates the annotations it reads itself, unrecorded
  * ([[WorkbookInteractionGrader.annotators]]).
  */
final case class GradingEvidence[T](answers: Seq[InteractionState[T]], annotations: Option[AnnotationReader[T]] = None) {
  /** Whether `graded` or a recorded answer satisfies `condition`: the graded answer counts as recorded, also when it is
    * graded without its history (a review of a submitted answer alone).
    */
  def exists(graded: T, condition: T => Boolean): Boolean = condition(graded) || answers.exists(answer => condition(answer.value))
}

object GradingEvidence {
  /** Neither answers besides the graded one nor recorded annotations: grading without a history. */
  def none[T]: GradingEvidence[T] = GradingEvidence(Nil)

  /** The answers the learner gave in `history`, in time order ([[InteractionHistory.order]]): DEFAULT answers are the
    * exercise's, which a cleanup removes once the learner answered. `annotations` reads the graded answer's annotations.
    */
  def of[F <: InteractionFormat](history: InteractionHistory[F],
      annotations: Option[AnnotationReader[InteractionFormat.State[F]]] = None): GradingEvidence[InteractionFormat.State[F]] =
    GradingEvidence(history.answerEvents.toSeq.filter(_.updateImportance != UpdateImportance.DEFAULT).sortBy(InteractionHistory.order)
      .map(event => InteractionState(event.newState, event.updateImportance, event.timestamp)), annotations)
}
