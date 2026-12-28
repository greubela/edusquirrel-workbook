package it.evadid.vm.execution.turtle

import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeDefineFunction

/** The turtle commands a program's code holds (its command sites), known without running it. */
object TurtleProgramAnalysis {

  /** Static analysis can also be requested without executing the program. */
  def commandSites(expression: BeExpression): List[TurtleCommandSite[Double]] = TurtleCommandSites(expression)

  /** The command sites in the code a run reaching `reach` runs ([[BeProgram.usedCode]]): the ones graders count. */
  def usedCommandSites(expression: BeExpression, reach: BeProgram.Reach): List[TurtleCommandSite[Double]] = {
    val functions = TurtleCommandSites.nodes(expression).collect { case (path, function: BeDefineFunction) => path -> function }
    commandSites(expression).filter { site =>
      val around = functions.filter((path, _) => site.path.startsWith(path))
      (around.nonEmpty || reach.startup) && around.forall((_, function) => reach.runs(function))
    }
  }

}
