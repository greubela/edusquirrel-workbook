package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.workbook.interactions.programming.{AdditionalProgrammingTestInfo, ProgramRunAnnotator, ProgrammingTestGrader}
import it.evadid.vm.execution.{ProgramEntry, ProgramRunRequest}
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

/** Compares what the answer draws from `entry` with `target`'s drawing as `comparison` says; a sample solution
  * draws the target from the same entry and the same input `lines`, so a call such as `koch(90, 2)` is compared with
  * the solution's call.
  * `publicDescription` says what the test checks where several shape tests need telling apart.
  */
case class RecreateShapeGrader(target: ShapeTarget, override val importance: GradingImportance, testId: String = "shape",
    comparison: ShapeComparison = ShapeComparison(), entry: ProgramEntry = ProgramEntry.start,
    publicDescription: Option[LanguageMapContentId] = None, lines: Seq[String] = Nil)
  extends ProgrammingTestGrader derives ReadWriter {
  def persistedName: String = RecreateShapeGrader.codec.persistedName

  require(comparison != null, "A shape test needs a comparison.")
  require(testId != null && testId.nonEmpty && testId == testId.trim, "A programming test needs a nonempty ID.")

  /** The drawing is compared from the run from [[entry]], an annotation of the answer ([[ProgramRunAnnotator]]). */
  override val annotators: Seq[WorkbookInteractionAnnotator[ProgrammingState, ?]] = List(ProgramRunAnnotator())

  // A sample solution holds runtime definitions (its libraries): the target is identified by its saved JSON instead.
  override protected def identityContent: ujson.Value = ujson.Obj("type" -> persistedName, "target" -> writeJs(target),
    "importance" -> writeJs(importance), "testId" -> testId, "comparison" -> writeJs(comparison), "entry" -> writeJs(entry),
    "publicDescription" -> writeJs(publicDescription), "lines" -> writeJs(lines))

  override protected def handleGrading(
      state: ProgrammingState,
      contextInformation: ExecutionContextInformation
  ): Future[Assessment[AdditionalProgrammingTestInfo]] =
    handleGrading(state, GradingEvidence.none[ProgrammingState], contextInformation)

  override protected def handleGrading(state: ProgrammingState, evidence: GradingEvidence[ProgrammingState],
      contextInformation: ExecutionContextInformation): Future[Assessment[AdditionalProgrammingTestInfo]] = {
    given scala.concurrent.ExecutionContext = contextInformation.futureExecutionContext
    val desired = targetDrawing(contextInformation).fold(Future.successful(None))(_.map(Some(_)))
    ProgramRunAnnotator.read(evidence, run).zip(desired).flatMap { (run, desired) =>
      val drawing = TurtleGraphic(run.completedTurtleCommands)
      // A drawing that cannot be compared is incorrect.
      desired.fold(Future.successful(TurtleGradingLogic.freeVerdict(drawing)))(target =>
        contextInformation.programs.comparison(drawing, target, comparison).map(_.fold(_ => Verdict.Incorrect, _.verdict)))
        .map(Assessment[AdditionalProgrammingTestInfo](_))
    }
  }

  /** The run whose drawing is compared: the answer's run from [[entry]], judged like a sample solution's
    * ([[ProgramRunRequest.graded]]).
    */
  lazy val run: ProgramRunRequest = ProgramRunRequest.graded(entry, lines)

  /** The drawing this test compares with: the target as drawn from [[entry]] with [[lines]] ([[ShapeTarget.drawing]]);
    * none for a free drawing.
    */
  def targetDrawing(execution: ExecutionContextInformation): Option[Future[TurtleGraphic]] = target.drawing(execution, entry, lines)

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
