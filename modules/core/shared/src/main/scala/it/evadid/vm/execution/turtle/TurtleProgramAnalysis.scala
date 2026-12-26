package it.evadid.vm.execution.turtle

import it.evadid.vm.execution.ExecutionLimits
import it.evadid.core.datastructures.geometry.Point
import it.evadid.vm.execution.turtle.TurtlePathBuilder
import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeDefineFunction
import it.evadid.vm.modules.BeModules
import it.evadid.vm.execution.BeProgramInterpreter

/**
  * Turtle view of the shared interpreter: authored call sites plus the drawing of one startup run.
  * Partial commands are retained and the completion status is reported explicitly.
  */
object TurtleProgramAnalysis {

  def apply(expression: BeExpression, limits: ExecutionLimits = ExecutionLimits(),
      isCancelled: () => Boolean = () => false): TurtleCommandExecutionInfo[Double] = {
    val execution = BeProgramInterpreter.run(expression, limits = limits, isCancelled = isCancelled)
    TurtleCommandExecutionInfo(execution.moduleCommands(BeModules.Turtle), commandSites(expression), execution.status)
  }

  /** Static analysis can also be requested without executing the program. */
  def commandSites(expression: BeExpression): List[TurtleCommandSite[Double]] = TurtleCommandSites(expression)

  /** The command sites outside the unused code ([[BeProgram.usedCode]]): the ones graders count. */
  def usedCommandSites(expression: BeExpression): List[TurtleCommandSite[Double]] = {
    val unused = TurtleCommandSites.nodes(expression).collect {
      case (path, function: BeDefineFunction) if BeProgram.isUnusedCode(function) => path
    }
    commandSites(expression).filterNot(site => unused.exists(path => site.path.startsWith(path)))
  }

  def toPathBuilder(expression: BeExpression, startPoint: Point[Double] = Point(0.0, 0.0),
      headingDeg: Double = TurtlePathBuilder.SnapHeadingDeg): TurtlePathBuilder[Double] =
    TurtlePathBuilder(startPoint, apply(expression).completedCommands, headingDeg)
}
