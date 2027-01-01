package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{English, Java, Python, SnapLanguage}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.modules.RobotFunctionality
import it.evadid.vm.naming.NamingStyle

/** The robot library ([[RobotFunctionality.operations]]): Python and Java call an operation as a static method of the
  * class `Robot` (`Robot.turn_left()`, `Robot.turnLeft()`, German `Robot.links_drehen()`), Snap as its block
  * (`robotTurnLeft`). The binder reads them by name
  * ([[named]]), in any spelling of the operation; their calls need the library (`KnownDependencies.robot`). Writers name
  * an operation in the program's human language ([[RobotFunctionality.Operation.spelled]]).
  */
private[evadid] object RobotIntrinsics extends NamedIntrinsicTheme {
  override def named(written: String): Option[NamedIntrinsic] = written.trim.split("\\.", -1).toList match {
    case owner :: name :: Nil if owner == RobotFunctionality.moduleName => RobotFunctionality.named(name).map { operation =>
      val method = RobotFunctionality.method(operation)
      NamedIntrinsic(operation.name, Some(BeIntrinsic.Robot), Some(method))
    }
    case _ => None
  }

  override val spellings: Seq[IntrinsicSpelling] = RobotFunctionality.operations.flatMap { operation =>
    val meaning = IntrinsicTheme.operation(BeIntrinsic.Robot, RobotFunctionality.moduleName, operation.canonical)
    Seq(Python -> NamingStyle.SnakeCase, Java -> NamingStyle.CamelCase).map((language, style) =>
      IntrinsicSpelling(language, Seq(RobotFunctionality.moduleName, operation.spelled(English, style)), Some(0), None, meaning)) :+
      // A custom block of the same selector is the program's own, as a definition shadows a name.
      IntrinsicSpelling(SnapLanguage, Seq(operation.snapSelector), Some(0), Some(operation.snapSelector), meaning)
  }
}
