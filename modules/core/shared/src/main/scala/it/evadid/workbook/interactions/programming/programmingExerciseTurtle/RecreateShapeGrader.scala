package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import it.evadid.workbook.interactions.programming.{AdditionalProgrammingTestInfo, ProgramRunAnnotator, ProgrammingTestGrader}
import it.evadid.vm.simulation.ProgramRunConfig
import it.evadid.workbook.abstractions.annotation.WorkbookInteractionAnnotator

import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader

import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.abstractions.FeedbackEntity.TestEntity
import it.evadid.workbook.abstractions.grading.{GradingResult, *}
import it.evadid.workbook.abstractions.FeedbackRunningBehavior.RUN_ONLY_MANUALLY
import it.evadid.workbook.interactions.programming.state.ProgrammingState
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
    ProgramRunAnnotator.read(evidence, ProgramRunConfig()).map { run =>
      val comparison = TurtleGradingLogic.compare(TurtleGraphic(run.completedTurtleCommands), desiredResult, comparisonPolicy)
      GradingResult[ProgrammingState, AdditionalProgrammingTestInfo](this, state, comparison.gradingStatus)
    }(using contextInformation.futureExecutionContext)

  /** Runs the program and records the target with each result, so it grades on request, not on every edit. */
  override def runningBehavior: FeedbackRunningBehavior = RUN_ONLY_MANUALLY

  override def gradingEntity: FeedbackEntity = TestEntity

}

object RecreateShapeGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[RecreateShapeGrader] = WorkbookInteractionGrader.codec("RecreateShapeGrader")
}
