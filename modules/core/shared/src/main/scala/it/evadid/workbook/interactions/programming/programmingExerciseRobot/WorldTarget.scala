package it.evadid.workbook.interactions.programming.programmingExerciseRobot

import it.evadid.vm.execution.robot.RobotWorld
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.ExecutionContextInformation
import upickle.default.ReadWriter
import upickle.implicits.key

import scala.concurrent.Future

/** The world a robot task asks for ([[RecreateWorldGrader]]): one written into the workbook, or what its sample
  * solution leaves of the start world, which runs when the world is needed ([[it.evadid.workbook.interactions.programming.forms.ProgramForms.run]]).
  */
enum WorldTarget derives ReadWriter {
  @key("Fixed") case Fixed(world: RobotWorld)
  @key("SampleSolution") case SampleSolution(program: ProgrammingState)

  /** The target world of a test starting in `start`: a written world as it is, else what the sample solution leaves. */
  def resolved(execution: ExecutionContextInformation, start: RobotWorld): Future[RobotWorld] = this match {
    case Fixed(world) => Future.successful(world)
    case SampleSolution(program) => execution.programs.run(program, RecreateWorldGrader.runIn(start))
      .map(RecreateWorldGrader.lastWorld(start, _))(using execution.futureExecutionContext)
  }

  /** The sample solution, where the target is what it leaves. */
  def sampleSolution: Option[ProgrammingState] = this match {
    case SampleSolution(program) => Some(program)
    case Fixed(_) => None
  }
}
