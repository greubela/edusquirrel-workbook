package it.evadid.vm.execution.python

import it.evadid.core.util.io.JsonText
import it.evadid.vm.execution.ProgramLogEntry
import it.evadid.vm.execution.turtle.{TurtleCommand, TurtleOperations}
import it.evadid.vm.modules.ModuleCommand
import it.evadid.vm.naming.BeEntityName
import upickle.default.*

/** What the recording stubs of execution Python ([[it.evadid.vm.conversion.ExecutionRecording]]) report when a program
  * runs in Pyodide: each call as a [[PythonModuleStubs.Recorded]] call, which reads as the turtle command the
  * interpreter records for the same call ([[TurtleCommand.fromCall]]), so both engines log the same typed commands.
  */
object PythonModuleStubs {
  /** A call of a stub as the stub reports it: the name it was called by, its number arguments and its text arguments
    * in order; keyword arguments are left out, as the interpreter leaves them out.
    */
  final case class Recorded(call: String, numbers: Seq[Double] = Nil, texts: Seq[String] = Nil) derives ReadWriter {
    def command: ModuleCommand = ModuleCommand.Turtle(TurtleCommand.fromCall(BeEntityName.fromCodeString(call), numbers, texts))
  }

  /** The log entry of a call a stub reported as `json`. */
  def entry(json: String): ProgramLogEntry = ProgramLogEntry.Module(JsonText.read[Recorded](json).command)

  /** Python that defines `record(name, args)`, which reports a stub's call to `report` as its [[Recorded]] JSON:
    * numbers are the finite ints and floats among the arguments (not booleans), texts the strings.
    */
  def recordFunction(report: String): String =
    s"""def record(name, args):
       |    import json as _json
       |    import math as _math
       |    numbers = [float(value) for value in args if type(value) in (int, float) and _math.isfinite(value)]
       |    texts = [value for value in args if type(value) is str]
       |    $report(_json.dumps({"call": name, "numbers": numbers, "texts": texts}))""".stripMargin
}
