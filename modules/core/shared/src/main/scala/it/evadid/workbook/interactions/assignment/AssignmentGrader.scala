package it.evadid.workbook.interactions.assignment

import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackEntity, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.grading.*
import upickle.default.ReadWriter

import java.time.Instant
import scala.concurrent.Future

/** Grades an assignment: on request, or with `immediate` on every change (as immediate verdicts,
  * docs/architecture/immediate-verdict-graders.md). The additional data is the number of correct assignments for the
  * feedback text; the wrong ones are marked by the renderer ([[AssignmentInteraction.wrongParts]]).
  */
case class AssignmentGrader(expected: Seq[Int], categoryCount: Int, immediate: Boolean = false)
  extends WorkbookInteractionGrader[AssignmentState, Int] derives ReadWriter {
  def persistedType: String = AssignmentGrader.codec.persistedType

  override val importance = GradingImportance.REQUIRED_TEST
  override val runningBehavior =
    if immediate then FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR else FeedbackRunningBehavior.RUN_ONLY_MANUALLY
  override val gradingEntity = FeedbackEntity.TestEntity

  override protected def handleGrading(state: AssignmentState, context: ExecutionContextInformation): Future[GradingResult[AssignmentState, Int]] = Future {
    val correct = AssignmentGrader.correctCount(expected, categoryCount, state)
    GradingResult(this, state, AssignmentGrader.status(correct, expected.size), None, Some(correct), Instant.now())
  }(using context.futureExecutionContext)
}

object AssignmentGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[AssignmentGrader] = WorkbookInteractionGrader.codec("AssignmentGrader")

  /** Per item: `None` while unassigned, else whether its category is the expected one. The grade and the marks of
    * wrong assignments ([[AssignmentInteraction.wrongParts]]) are both derived from it. */
  def verdicts(expected: Seq[Int], categoryCount: Int, state: AssignmentState): Seq[Option[Boolean]] =
    state.sanitized(expected.size, categoryCount, withReasons = false).categoryByItem.zip(expected)
      .map((selected, answer) => selected.map(_ == answer))

  def correctCount(expected: Seq[Int], categoryCount: Int, state: AssignmentState): Int =
    verdicts(expected, categoryCount, state).count(_.contains(true))

  /** Items assigned to a wrong category; unassigned items are no mistakes. */
  def wrongAssignments(expected: Seq[Int], categoryCount: Int, state: AssignmentState): Set[Int] =
    verdicts(expected, categoryCount, state).zipWithIndex.collect { case (Some(false), index) => index }.toSet

  def status(correct: Int, total: Int): GradingStatus =
    if correct == total then GradingStatus.Correct
    else if correct == 0 then GradingStatus.Incorrect
    else GradingStatus.PartiallyCorrect
}
