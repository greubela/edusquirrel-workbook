package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{English, German, Java, Python, SnapLanguage}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.execution.behaviour.{Behaviour, RuntimeValue, WorldStep}
import it.evadid.vm.execution.robot.RobotWorld
import it.evadid.vm.modules.{ModuleCommand, RobotCommand, RobotFunctionality}
import it.evadid.vm.modules.RobotFunctionality.Kind
import it.evadid.vm.naming.{ErrorKind, NamingStyle}

/** The robot library ([[RobotFunctionality.operations]]): Python and Java call an operation as a static method of the
  * class `Robot` (`Robot.turn_left()`, `Robot.turnLeft()`, German `Robot.links_drehen()`), Snap as its block
  * (`robotTurnLeft`). Their calls need the library (`KnownDependencies.robot`). Writers name an operation in the program's
  * human language ([[RobotFunctionality.Operation.spelled]]), in which each language reads it too.
  */
private[evadid] object RobotIntrinsics extends IntrinsicTheme {

  import IntrinsicTheme.{call, reading}

  /** The calls of `operation` in `style`, by its English and its German name. */
  private def calls(operation: RobotFunctionality.Operation, style: NamingStyle): Notation =
    call(RobotFunctionality.moduleName, operation.spelled(English, style)).reading(
      SourceForm.Call(Seq(RobotFunctionality.moduleName, operation.spelled(German, style))))

  private def stopped(reason: String): RuntimeValue.Error = RuntimeValue.Error(ErrorKind.InvalidState, reason)

  /** An action changes the robot's world, whose rules decide ([[RobotWorld]]), or ends in an error with the world's reason; a
    * query is recorded with its answer.
    */
  override val operations: Seq[SharedOperation] = RobotFunctionality.operations.map { operation =>
    SharedOperation.fixed(RobotFunctionality.method(operation))(
      Python -> calls(operation, NamingStyle.SnakeCase),
      Java -> calls(operation, NamingStyle.CamelCase),
      SnapLanguage -> call(operation.snapSelector))(Behaviour.InWorld(_.robot.fold(WorldStep(failure = Some(stopped(RobotWorld.noWorld))))(world =>
      operation.kind match {
        case Kind.Does(action) => world.apply(action) match {
          case Left(reason) => WorldStep(failure = Some(stopped(reason)))
          case Right(next) => WorldStep(command = Some(ModuleCommand.Robot(RobotCommand(operation.canonical))), robot = Some(next))
        }
        case Kind.Asks(query) =>
          val answer = world.answer(query)
          WorldStep(RuntimeValue.truth(answer), Some(ModuleCommand.Robot(RobotCommand(operation.canonical, Some(answer)))))
      })))
  }
}
