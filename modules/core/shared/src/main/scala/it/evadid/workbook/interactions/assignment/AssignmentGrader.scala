package it.evadid.workbook.interactions.assignment

import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackEntity, FeedbackRunningBehavior}
import it.evadid.workbook.abstractions.grading.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.elements.WorkbookContent
import upickle.default.ReadWriter

import scala.concurrent.Future

/** Grades an assignment: on request, or with `immediate` on every change (as immediate verdicts,
  * docs/architecture/immediate-verdict-graders.md). The additional data is the number of correct assignments for the
  * feedback text; the wrong ones are marked by the renderer ([[AssignmentInteraction.wrongParts]]). `explanations` (by
  * item index, optional) say why an item's category is right; a correct answer shows all of them, as a correct choice
  * shows its explanations ([[it.evadid.workbook.interactions.choice.ChoiceGrader]]).
  */
case class AssignmentGrader(expected: Seq[Int], categoryCount: Int, immediate: Boolean = false,
    explanations: Map[Int, LanguageMapContentId] = Map.empty)
  extends WorkbookInteractionGrader[AssignmentState, Int] derives ReadWriter {
  def persistedName: String = AssignmentGrader.codec.persistedName

  // Without explanations the identity leaves them out, so saved checks of assignments authored before explanations
  // existed still find their grader.
  override protected def identityContent: ujson.Value = {
    val identity = super.identityContent
    if explanations.isEmpty then identity("parameters").obj.remove("explanations")
    identity
  }

  override val importance = GradingImportance.REQUIRED_TEST
  override val runningBehavior =
    if immediate then FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR else FeedbackRunningBehavior.RUN_ONLY_MANUALLY
  override val gradingEntity = FeedbackEntity.TestEntity

  override protected def handleGrading(state: AssignmentState, context: ExecutionContextInformation): Future[Assessment[Int]] = Future {
    val correct = AssignmentGrader.correctCount(expected, categoryCount, state)
    val explained = Option.when(correct == expected.size && explanations.nonEmpty)(
      WorkbookContent.CombinedContent(expected.indices.flatMap(explanations.get).map(WorkbookContent(_))))
    Assessment(AssignmentGrader.status(correct, expected.size), explained, Some(correct))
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

  def status(correct: Int, total: Int): Verdict =
    if correct == total then Verdict.Correct
    else if correct == 0 then Verdict.Incorrect
    else Verdict.PartiallyCorrect
}
