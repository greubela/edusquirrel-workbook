package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{English, Java, Python, Scala, SnapLanguage}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.execution.behaviour.{Behaviour, RuntimeValue, WorldStep}
import it.evadid.vm.execution.robot.RobotWorld
import it.evadid.vm.modules.{ModuleCommand, RobotCommand, RobotFunctionality}
import it.evadid.vm.modules.RobotFunctionality.Kind
import it.evadid.vm.naming.{ErrorKind, NamingStyle}

/** The robot library ([[RobotFunctionality.operations]]): Python and Java call an operation as a static method of the
  * class `Robot` (`Robot.turn_left()`, `Robot.turnLeft()`, German `Robot.links_drehen()`), Snap as its block
  * (`robotTurnLeft`). The binder reads them by name
  * ([[named]]), in any spelling of the operation; their calls need the library (`KnownDependencies.robot`). Writers name
  * an operation in the program's human language ([[RobotFunctionality.Operation.spelled]]).
  */
private[evadid] object RobotIntrinsics extends NamedIntrinsicTheme {

  import IntrinsicTheme.call

  override def named(written: String): Option[NamedIntrinsic] = written.trim.split("\\.", -1).toList match {
    case owner :: name :: Nil if owner == RobotFunctionality.moduleName => RobotFunctionality.named(name).map { operation =>
      val method = RobotFunctionality.method(operation)
      NamedIntrinsic(operation.name, Some(BeIntrinsic.Robot), Some(method))
    }
    case _ => None
  }

  private def stopped(reason: String): RuntimeValue.Error = RuntimeValue.Error(ErrorKind.InvalidState, reason)

  /** An action changes the robot's world, whose rules decide ([[RobotWorld]]), or ends in an error with the world's reason; a
    * query is recorded with its answer.
    */
  override val operations: Seq[SharedOperation] = RobotFunctionality.operations.map { operation =>
    SharedOperation.fixed(RobotFunctionality.method(operation))(
      Python -> call(RobotFunctionality.moduleName, operation.spelled(English, NamingStyle.SnakeCase)),
      Java -> call(RobotFunctionality.moduleName, operation.spelled(English, NamingStyle.CamelCase)),
      Scala -> call(RobotFunctionality.moduleName, operation.spelled(English, NamingStyle.CamelCase)),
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
