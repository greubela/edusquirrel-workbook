package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import it.evadid.vm.execution.turtle.TurtleGraphic

import it.evadid.workbook.interactions.programming.{AdditionalProgrammingTestInfo, ProgramRunAnnotator, ProgrammingTestGrader}
import it.evadid.vm.execution.ProgramRunRequest
import it.evadid.workbook.abstractions.annotation.WorkbookInteractionAnnotator

import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader

import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.abstractions.FeedbackEntity.TestEntity
import it.evadid.workbook.abstractions.grading.{GradingResult, *}
import it.evadid.workbook.abstractions.FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.ExecutionContextInformation
import upickle.default.*

import scala.concurrent.Future

case class RecreateShapeGrader(desiredResult: TurtleGraphic, override val importance: GradingImportance, testId: String = "shape",
    comparisonPolicy: TurtleDrawingPolicy = TurtleDrawingPolicy.Strokes)
  extends ProgrammingTestGrader derives ReadWriter {
  def persistedType: String = RecreateShapeGrader.codec.persistedType

  require(comparisonPolicy != null, "A shape comparison needs a drawing policy.")
  require(testId != null && testId.nonEmpty && testId == testId.trim, "A programming test needs a nonempty ID.")

  /** The drawing is compared from the startup run, an annotation of the answer ([[ProgramRunAnnotator]]). */
  override val annotators: Seq[WorkbookInteractionAnnotator[ProgrammingState, ?]] = List(ProgramRunAnnotator())

  override protected def handleGrading(
      state: ProgrammingState,
      contextInformation: ExecutionContextInformation
  ): Future[GradingResult[ProgrammingState, AdditionalProgrammingTestInfo]] =
    handleGrading(state, GradingEvidence.none[ProgrammingState], contextInformation)

  override protected def handleGrading(state: ProgrammingState, evidence: GradingEvidence[ProgrammingState],
      contextInformation: ExecutionContextInformation): Future[GradingResult[ProgrammingState, AdditionalProgrammingTestInfo]] =
    ProgramRunAnnotator.read(evidence, ProgramRunRequest()).map { run =>
      GradingResult[ProgrammingState, AdditionalProgrammingTestInfo](this, state,
        TurtleGradingLogic.gradingStatus(TurtleGraphic(run.completedTurtleCommands), desiredResult, comparisonPolicy))
    }(using contextInformation.futureExecutionContext)

  /** Grades after each change of at least MINOR importance, as the editor's comparison with the target is shown anyway:
    * it reads the static run the exercise records after such a change ([[it.evadid.workbook.interactions.programming.ProgramTraceAnnotator.all]]), so only the
    * comparison is added.
    */
  override def runningBehavior: FeedbackRunningBehavior = RUN_ON_AT_LEAST_MINOR

  override def gradingEntity: FeedbackEntity = TestEntity

}

object RecreateShapeGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[RecreateShapeGrader] = WorkbookInteractionGrader.codec("RecreateShapeGrader")
}
