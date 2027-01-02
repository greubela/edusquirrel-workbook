package it.evadid.vm.execution

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.core.datastructures.geometry.Point
import it.evadid.vm.execution.turtle.{TurtleCommandExecutionInfo, TurtleGraphic, TurtlePathBuilder, TurtleProgramAnalysis}
import it.evadid.vm.modules.BeModules
import it.evadid.vm.state.ProgrammingStateBeExpression

/** Runs of the static interpreter ([[BeProgramInterpreter.run]]) for specs of the interpreter and of what programs do.
  * Product code runs programs only through a request to an engine
  * ([[it.evadid.workbook.interactions.programming.forms.ProgramForms.run]]).
  */
object StaticRuns {

  extension (state: ProgrammingStateBeExpression) {
    /** The startup run. */
    def startupRun: ProgramExecution = BeProgramInterpreter.run(state.expression)

    /** The run from `entry` within `limits`. */
    def staticRun(entry: ProgramEntry = ProgramEntry.start, limits: ExecutionLimits = ExecutionLimits()): ProgramExecution =
      BeProgramInterpreter.run(RunnableProgram.of(state, entry).expression.fold(reason => throw IllegalArgumentException(reason), _.expression), entry, limits)

    /** The turtle commands of the startup run, with the program's command sites. */
    def startupTurtleRun: TurtleCommandExecutionInfo[Double] = staticTurtleRun(state.expression)

    /** What the startup run draws. */
    def startupDrawing: TurtleGraphic = TurtleGraphic(startupTurtleRun.completedCommands)
  }

  /** The turtle commands of the startup run of `expression` within `limits`, with its command sites. */
  def staticTurtleRun(expression: BeExpression, limits: ExecutionLimits = ExecutionLimits(),
      isCancelled: () => Boolean = () => false): TurtleCommandExecutionInfo[Double] = {
    val execution = BeProgramInterpreter.run(expression, limits = limits, isCancelled = isCancelled)
    TurtleCommandExecutionInfo(execution.moduleCommands(BeModules.Turtle), TurtleProgramAnalysis.commandSites(expression),
      execution.status)
  }

  /** The path the startup run of `expression` draws, from the origin with Snap's heading. */
  def staticPath(expression: BeExpression): TurtlePathBuilder[Double] =
    TurtlePathBuilder(Point(0.0, 0.0), staticTurtleRun(expression).completedCommands, TurtlePathBuilder.SnapHeadingDeg)
}
