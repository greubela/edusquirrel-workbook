package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import it.evadid.vm.execution.turtle.TurtleGraphic

import it.evadid.workbook.interactions.programming.{AdditionalProgrammingTestInfo, ProgramRunAnnotator, ProgrammingTestGrader}
import it.evadid.vm.execution.{ProgramEngine, ProgramRunRequest}
import it.evadid.workbook.abstractions.annotation.WorkbookInteractionAnnotator

import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader

import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.abstractions.FeedbackEntity.TestEntity
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.abstractions.FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.ExecutionContextInformation
import upickle.default.*

import scala.concurrent.Future

/** Compares the answer's drawing with `target`'s as `comparisonPolicy` says. */
case class RecreateShapeGrader(target: ShapeTarget, override val importance: GradingImportance, testId: String = "shape",
    comparisonPolicy: TurtleDrawingPolicy = TurtleDrawingPolicy.Strokes)
  extends ProgrammingTestGrader derives ReadWriter {
  def persistedName: String = RecreateShapeGrader.codec.persistedName

  require(comparisonPolicy != null, "A shape comparison needs a drawing policy.")
  require(testId != null && testId.nonEmpty && testId == testId.trim, "A programming test needs a nonempty ID.")

  /** The drawing is compared from the startup run, an annotation of the answer ([[ProgramRunAnnotator]]). */
  override val annotators: Seq[WorkbookInteractionAnnotator[ProgrammingState, ?]] = List(ProgramRunAnnotator())

  // A sample solution holds runtime definitions (its libraries): the target is identified by its saved JSON instead.
  override protected def identityContent: ujson.Value = ujson.Obj("type" -> persistedName, "target" -> writeJs(target),
    "importance" -> writeJs(importance), "testId" -> testId, "comparisonPolicy" -> writeJs(comparisonPolicy))

  override protected def handleGrading(
      state: ProgrammingState,
      contextInformation: ExecutionContextInformation
  ): Future[Assessment[AdditionalProgrammingTestInfo]] =
    handleGrading(state, GradingEvidence.none[ProgrammingState], contextInformation)

  override protected def handleGrading(state: ProgrammingState, evidence: GradingEvidence[ProgrammingState],
      contextInformation: ExecutionContextInformation): Future[Assessment[AdditionalProgrammingTestInfo]] = {
    given scala.concurrent.ExecutionContext = contextInformation.futureExecutionContext
    ProgramRunAnnotator.read(evidence, ProgramRunRequest(engine = ProgramEngine.PyodideOrStatic)).zip(target.drawing(contextInformation)).map { (run, desired) =>
      Assessment[AdditionalProgrammingTestInfo](TurtleGradingLogic.verdict(TurtleGraphic(run.completedTurtleCommands), desired, comparisonPolicy))
    }
  }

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
