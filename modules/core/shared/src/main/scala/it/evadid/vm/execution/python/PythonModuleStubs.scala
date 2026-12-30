package it.evadid.vm.execution.python

import it.evadid.core.util.io.JsonText
import it.evadid.vm.execution.{ProgramLine, ProgramLogEntry}
import it.evadid.vm.execution.turtle.{TurtleCommand, TurtleOperations}
import it.evadid.vm.conversion.ExecutionRecording
import it.evadid.vm.modules.{ArduinoCommand, ModuleCommand, RobotCommand}
import it.evadid.vm.naming.BeEntityName
import upickle.default.*

/** What the recording stubs of execution Python ([[it.evadid.vm.conversion.ExecutionRecording]]) report when a program
  * runs in Pyodide: each call as a [[PythonModuleStubs.Recorded]] call, which reads as the command the interpreter
  * records for the same call (a turtle's, [[TurtleCommand.fromCall]], the Arduino library's, [[ArduinoCommand]], or the robot's, [[RobotCommand]]), so
  * both engines log the same typed commands.
  */
object PythonModuleStubs {
  /** A call of a stub as the stub reports it: the name it was called by (an Arduino operation's as
    * [[ExecutionRecording.arduinoCall]]), its number arguments and its text arguments in order, and what a read
    * `answered`, and the line of the program's code that made it (`at`); other keyword arguments are left out, as the
    * interpreter leaves them out.
    */
  final case class Recorded(call: String, numbers: Seq[Double] = Nil, texts: Seq[String] = Nil, at: Option[ProgramLine] = None,
      answered: Option[Double] = None) derives ReadWriter {
    def command: ModuleCommand = (operation(ExecutionRecording.arduinoCall), operation(ExecutionRecording.robotCall)) match {
      case (Some(arduino), _) => ModuleCommand.Arduino(ArduinoCommand(arduino, numbers, answered))
      // A query's answer arrives as 1 or 0, as the runtime records only numbers.
      case (_, Some(robot)) => ModuleCommand.Robot(RobotCommand(robot, answered.map(_ != 0)))
      case _ => ModuleCommand.Turtle(TurtleCommand.fromCall(BeEntityName.fromCodeString(call), numbers, texts))
    }

    /** The operation `call` names when the stubs of a module report calls as `reported(operation)`. */
    private def operation(reported: String => String): Option[String] =
      Option.when(call.startsWith(reported("")))(call.drop(reported("").length))
  }

  /** The log entry of a call a stub reported as `json`. */
  def entry(json: String): ProgramLogEntry = {
    val recorded = JsonText.read[Recorded](json)
    ProgramLogEntry.Module(recorded.command, recorded.at)
  }
}
