package it.evadid.workbook.interactions.choice


import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.core.datastructures.language.{LanguageMapContentId, WorkbookContent}
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction.*
import it.evadid.workbook.abstractions.ExecutionContextInformation
import java.time.Instant
import scala.concurrent.Future
import upickle.default.ReadWriter

/** Grades the selected options. `explanations` (by option index, optional) say why an option is right or wrong: a wrong
  * single choice shows the chosen option's, a correct answer all of them; a multiple choice that is not yet correct
  * shows only the general request to try again. Without explanations the chosen option's own feedback is shown.
  */
case class ChoiceGrader(options: Seq[ChoiceOptionWorkbookContent], allowMultiple: Boolean,
    runningBehavior: FeedbackRunningBehavior, explanations: Map[Int, LanguageMapContentId] = Map.empty)
    extends WorkbookInteractionGrader[ChoiceState, Unit] derives ReadWriter {
  def persistedType: String = ChoiceGrader.codec.persistedType
  // Without explanations the identity leaves them out, so saved checks of choices authored before explanations existed
  // (the deployed Monks workbook) still find their grader.
  override protected def identityContent: ujson.Value =
    if explanations.isEmpty then {
      import it.evadid.core.util.crypto.ContentIdentity.json
      ujson.Obj("type" -> persistedType, "parameters" -> ujson.Obj("options" -> json(options), "allowMultiple" -> json(allowMultiple),
        "runningBehavior" -> json(runningBehavior)))
    } else super.identityContent
  override val importance = GradingImportance.REQUIRED_TEST
  override val gradingEntity = FeedbackEntity.TestEntity
  override protected def handleGrading(state: ChoiceState, context: ExecutionContextInformation): Future[GradingResult[ChoiceState, Unit]] = Future {
    require(state.selectionEvents.forall(event => options.contains(event.selected)), "Choice does not belong to this exercise")
    val selected = state.selectedOptions
    require(allowMultiple || selected.size <= 1, "Only one choice may be selected")
    val grades = selected.flatMap(_.gradingForChoice)
    val expected = options.filter(_.gradingForChoice.exists(_.answerCorrectness.isCorrect)).toSet
    val status = if selected.isEmpty then GradingStatus.Incorrect
      else if !allowMultiple then grades.head.answerCorrectness
      else if ChoiceGrader.wrongSelections(options, state).nonEmpty then GradingStatus.Incorrect
      else if selected.toSet == expected then GradingStatus.Correct
      else GradingStatus.PartiallyCorrect
    val allExplanations = options.indices.flatMap(explanations.get).map(WorkbookContent(_))
    val feedback =
      if explanations.isEmpty then Option.when(!allowMultiple)(grades.headOption.map(g => WorkbookContent(g.feedbackIfChosen))).flatten
      else if status == GradingStatus.Correct then Some(WorkbookContent.CombinedContent(allExplanations))
      else if allowMultiple || selected.isEmpty then Some(WorkbookContent(ChoiceGrader.tryAgain))
      else explanations.get(options.indexOf(selected.head)).map(WorkbookContent(_))
        .orElse(grades.headOption.map(g => WorkbookContent(g.feedbackIfChosen)))
    GradingResult(this, state, status, feedback, None, Instant.now())
  }(using context.futureExecutionContext)
}

object ChoiceGrader {
  /** The general request to try again. */
  val tryAgain: LanguageMapContentId = LanguageMapContentId("digitalWorkbooks/tryAgain")
  lazy val codec: WorkbookInteractionGrader.Codec[ChoiceGrader] = WorkbookInteractionGrader.codec("ChoiceGrader")
  /** Indices of the selected options graded incorrect. A multiple choice with one of them is incorrect, and they are
    * the options marked after a failed check ([[WorkbookContentChoiceInteraction.wrongParts]]). */
  def wrongSelections(options: Seq[ChoiceOptionWorkbookContent], state: ChoiceState): Set[Int] =
    options.zipWithIndex.collect { case (option, index) if state.selectedOptions.contains(option) &&
      option.gradingForChoice.exists(_.answerCorrectness == GradingStatus.Incorrect) => index }.toSet
}
