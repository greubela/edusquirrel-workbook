package it.evadid.workbook.interactions.choice

import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction.{ChoiceOption, ChoiceState}
import it.evadid.workbook.abstractions.ExecutionContextInformation
import scala.concurrent.Future
import upickle.default.ReadWriter

/** Grades the selected options against the right ones (`expected`, by index into `options`) when the learner checks.
  * Feedback, as the choice showed it before: a right answer shows all options' explanations where there are any (as a
  * right assignment shows its items'), else a single choice the general confirmation and a multiple choice nothing. A
  * wrong single choice shows the chosen option's explanation, else the general request to try again. A multiple choice
  * that is not yet right, or a choice with nothing selected, shows that request only where its options have
  * explanations, else nothing.
  */
case class ChoiceGrader(options: Seq[ChoiceOption], multiple: Boolean, expected: Seq[Int])
  extends WorkbookInteractionGrader[ChoiceState, Unit] derives ReadWriter {
  def persistedName: String = ChoiceGrader.codec.persistedName

  override val importance = GradingImportance.REQUIRED_TEST
  override val runningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY
  override val gradingEntity = FeedbackEntity.TestEntity

  override protected def handleGrading(state: ChoiceState, context: ExecutionContextInformation): Future[Assessment[Unit]] = Future {
    val selected = ChoiceGrader.selectedIndices(options, state)
    val wrong = ChoiceGrader.wrongSelections(options, expected, state)
    val status = if selected.isEmpty || wrong.nonEmpty then Verdict.Incorrect
    else if selected.toSet == expected.toSet then Verdict.Correct
    else Verdict.PartiallyCorrect
    val explanations = options.zipWithIndex.flatMap((option, index) => option.explanation.map(index -> _)).toMap
    val feedback =
      if status == Verdict.Correct then
        if explanations.nonEmpty then Some(WorkbookContent.CombinedContent(options.indices.flatMap(explanations.get).map(WorkbookContent(_))))
        else Option.when(!multiple)(WorkbookContent(ChoiceGrader.correct))
      else if multiple || selected.isEmpty then Option.when(explanations.nonEmpty)(WorkbookContent(ChoiceGrader.tryAgain))
      else Some(WorkbookContent(selected.headOption.flatMap(explanations.get).getOrElse(ChoiceGrader.tryAgain)))
    Assessment(status, feedback, None)
  }(using context.futureExecutionContext)
}

object ChoiceGrader {
  /** The general confirmation of a right answer. */
  val correct: LanguageMapContentId = LanguageMapContentId("digitalWorkbooks/correct")
  /** The general request to try again. */
  val tryAgain: LanguageMapContentId = LanguageMapContentId("digitalWorkbooks/tryAgain")
  lazy val codec: WorkbookInteractionGrader.Codec[ChoiceGrader] = WorkbookInteractionGrader.codec("ChoiceGrader")

  /** Indices of the selected options among `options`, in the order they were selected. */
  def selectedIndices(options: Seq[ChoiceOption], state: ChoiceState): Seq[Int] =
    state.selected.map(selected => options.indexWhere(_.content == selected)).filter(_ >= 0)

  /** Indices of the selected options that are not right. A choice with one of them is incorrect, and they are the
    * options marked after a failed assessment ([[WorkbookContentChoiceInteraction.wrongParts]],
    * [[it.evadid.workbook.reports.CheckReport]]). */
  def wrongSelections(options: Seq[ChoiceOption], expected: Seq[Int], state: ChoiceState): Set[Int] =
    selectedIndices(options, state).filterNot(expected.contains).toSet
}
