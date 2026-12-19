package it.evadid.vm.execution.unittest

import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.vm.state.snap.SnapBlockCatalog
import upickle.default.ReadWriter

case class ProgrammingTestProgramObservation(commandCount: Int, commands: Seq[TurtleCommand[Double]]) derives ReadWriter {

  import ProgrammingTestProgramObservation.*

  require(commandCount >= 0 && commandCount <= MaxCommands, "Invalid observed command count.")
  require(commands != null && commands.size == math.min(PrefixLength, commandCount), "Invalid observed command prefix.")
  require(commands.forall(command => command != null && command.name != null && command.args != null && command.stringArgs != null &&
    !command.isInstanceOf[TurtleCommand.Unsupported[?]] && command.stringArgs.isEmpty && commandArity(command.name.universalInterpretation()).contains(command.args.size) &&
    command.args.forall(value => value.isFinite && math.abs(value) <= MaxMagnitude)), "Invalid observed command.")

  def omittedCommands: Int = commandCount - commands.size
}

object ProgrammingTestProgramObservation {
  private[evadid] val MaxCommands = 10000
  private[evadid] val PrefixLength = 32
  private[evadid] val MaxMagnitude = 9007199254740991d
  private val numericArities = SnapBlockCatalog.Primitives.filter(primitive =>
      primitive.snapSelector != "receiveGo" && primitive.inputKinds.forall(_ == SnapBlockCatalog.SnapInputKind.Numeric))
    .map(primitive => primitive.command.replace("_", "").toLowerCase -> primitive.arity).toMap

  private[evadid] def commandArity(name: String): Option[Int] =
    Option(name).filter(_.length <= 64).map(_.replace("_", "").toLowerCase).flatMap(numericArities.get)
}
