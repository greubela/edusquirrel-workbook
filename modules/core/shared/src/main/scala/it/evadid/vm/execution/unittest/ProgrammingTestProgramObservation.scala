package it.evadid.vm.execution.unittest

import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.vm.execution.turtle.{TurtleOperation, TurtleOperations}
import upickle.default.ReadWriter

case class ProgrammingTestProgramObservation(commandCount: Int, commands: Seq[TurtleCommand[Double]]) derives ReadWriter {

  import ProgrammingTestProgramObservation.*

  require(commandCount >= 0 && commandCount <= MaxCommands, "Invalid observed command count.")
  require(commands != null && commands.size == math.min(PrefixLength, commandCount), "Invalid observed command prefix.")
  require(commands.forall(command => command != null && command.name != null && command.args != null && command.stringArgs != null &&
    comparable(command)), "Invalid observed command.")

  def omittedCommands: Int = commandCount - commands.size
}

object ProgrammingTestProgramObservation {
  private[evadid] val MaxCommands = 10000
  private[evadid] val PrefixLength = 32
  private[evadid] val MaxMagnitude = 9007199254740991d
  /** The most numbers a turtle call takes (`circle`'s radius, extent and steps, `color`'s red, green and blue): the
    * harness accepts no more.
    */
  private[evadid] val MaxArguments = 3

  /** Whether a test compares `command`: a drawing command ([[TurtleOperations]]) of numbers alone, at most
    * [[MaxArguments]] of them, each finite and within [[MaxMagnitude]].
    */
  private[evadid] def comparable(command: TurtleCommand[Double]): Boolean =
    command != null && command.args != null && command.stringArgs != null && !command.isInstanceOf[TurtleCommand.Unsupported[?]] &&
      command.stringArgs.isEmpty && command.args.size <= MaxArguments &&
      command.args.forall(value => value.isFinite && math.abs(value) <= MaxMagnitude)

  /** How many numbers a call of `operation` may have for a test to compare it: those of [[comparable]] commands. */
  private[evadid] def comparedArities(operation: TurtleOperation): Seq[Int] =
    (0 to MaxArguments).filter(count => operation.decode[Double](Seq.fill(count)(0.0), Nil).exists(comparable))
}
