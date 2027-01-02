package it.evadid.workbook.interactions.programming.programmingExerciseRobot

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.error.SerializedException
import it.evadid.vm.execution.robot.RobotWorld
import it.evadid.vm.execution.{ExecutionOutcome, ModuleInputs, ProgramEntry, ProgramExecutionRecord, ProgramRunRequest}
import it.evadid.vm.modules.{BeModules, RobotFunctionality}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackEntity, FeedbackRunningBehavior, InteractionEditorLabel}
import it.evadid.workbook.abstractions.annotation.WorkbookInteractionAnnotator
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.interactions.programming.{AdditionalProgrammingTestInfo, ProgramRunAnnotator, ProgrammingTestGrader}
import upickle.default.*

import scala.concurrent.Future

/** Runs the answer in the world `start` and compares the world it leaves with `target`'s, as Robot Karol judges a task
  * ([[RobotWorld.sameAs]]: bricks, marks and cubes, wherever the robot stands). A task with several start worlds has one
  * such test per world, each with its own `testId`.
  */
case class RecreateWorldGrader(testId: String, start: RobotWorld, target: WorldTarget,
    override val importance: GradingImportance = GradingImportance.REQUIRED_TEST)
  extends ProgrammingTestGrader derives ReadWriter {
  def persistedName: String = RecreateWorldGrader.codec.persistedName

  require(testId.nonEmpty && testId == testId.trim, "A programming test needs a nonempty ID.")

  /** A robot task runs the program from its start. */
  def entry: ProgramEntry = ProgramEntry.start

  override val annotators: Seq[WorkbookInteractionAnnotator[ProgrammingState, ?]] = List(ProgramRunAnnotator())

  /** The run compared: the answer from its start in [[start]], judged like a sample solution's
    * ([[ProgramRunRequest.graded]]).
    */
  lazy val run: ProgramRunRequest = RecreateWorldGrader.runIn(start)

  /** The world this test asks for. */
  def targetWorld(execution: ExecutionContextInformation): Future[RobotWorld] = target.resolved(execution, start)

  override protected def handleGrading(state: ProgrammingState, context: ExecutionContextInformation)
  : Future[Assessment[AdditionalProgrammingTestInfo]] =
    handleGrading(state, GradingEvidence.none[ProgrammingState], context)

  override protected def handleGrading(state: ProgrammingState, evidence: GradingEvidence[ProgrammingState],
      context: ExecutionContextInformation): Future[Assessment[AdditionalProgrammingTestInfo]] = {
    given scala.concurrent.ExecutionContext = context.futureExecutionContext
    ProgramRunAnnotator.read(evidence, run).zip(targetWorld(context)).map { (recorded, desired) =>
      val (verdict, message) = evaluate(recorded, desired)
      Assessment(verdict, message.filter(_ => importance != GradingImportance.HIDDEN_TEST).map(WorkbookContent(_)), None)
    }
  }

  /** The verdict on `recorded`, a run of this test, against `desired`, with what the learner is told when it fails. */
  def evaluate(recorded: ProgramExecutionRecord, desired: RobotWorld): (Verdict, Option[LanguageMapContentId]) = recorded.outcome match {
    case ExecutionOutcome.Completed =>
      if RecreateWorldGrader.lastWorld(start, recorded).sameAs(desired) then (Verdict.Correct, None)
      else (Verdict.Incorrect, Some(InteractionEditorLabel.RobotWorld("Different")))
    case ExecutionOutcome.Failed(_) | ExecutionOutcome.Unrunnable(_) => (Verdict.Incorrect, Some(InteractionEditorLabel.RobotWorld("Stopped")))
    case ExecutionOutcome.LimitExceeded | ExecutionOutcome.TimedOut(_) => (Verdict.Incorrect, Some(InteractionEditorLabel.RobotWorld("Limit")))
    case ExecutionOutcome.Cancelled => throw SerializedException("The program run was cancelled before it ended.")
  }

  /** Grades after each change of at least MINOR importance, as the editor shows the world the answer leaves anyway. */
  override def runningBehavior: FeedbackRunningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR

  override def gradingEntity: FeedbackEntity = FeedbackEntity.TestEntity
}

object RecreateWorldGrader {
  lazy val codec: WorkbookInteractionGrader.Codec[RecreateWorldGrader] = WorkbookInteractionGrader.codec("RecreateWorldGrader")

  /** The inputs of a run in `world`. */
  def inputs(world: RobotWorld): ModuleInputs = ModuleInputs.none.withWorld(RobotFunctionality.moduleName, world)

  /** A graded run of a program from its start in `world`. */
  def runIn(world: RobotWorld): ProgramRunRequest = ProgramRunRequest.graded().copy(inputs = inputs(world))

  /** The world `recorded`, a run in `start`, leaves: `start` after the robot commands it recorded. */
  def lastWorld(start: RobotWorld, recorded: ProgramExecutionRecord): RobotWorld =
    start.replay(recorded.commands(BeModules.Robot)).last
}
