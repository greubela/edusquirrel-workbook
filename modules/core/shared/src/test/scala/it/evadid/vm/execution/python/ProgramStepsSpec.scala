package it.evadid.vm.execution.python

import it.evadid.vm.execution.ProgramEntry

import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.vm.naming.BeEntityName
import munit.FunSuite

import java.time.Instant

class ProgramStepsSpec extends FunSuite {
  private val at = Instant.EPOCH

  private def call(text: String) = ProgramLogEvent(at, ProgramLogKind.Call, ProgramLogEvent.callMessage(PythonConsoleProgram.turtleReceiver, text))

  private def step(line: Int, log: ProgramLogEvent*) = ProgramStep(line, Vector.empty, log.toVector)

  test("the turtle commands before a step are the traced turtle calls of the steps before it, decoded as the interpreter decodes them") {
    val steps = ProgramSteps(Vector.empty, Vector(
      step(1, call("forward(100)"), ProgramLogEvent(at, ProgramLogKind.Call, "square(100)")),
      step(2, call("write('a, \\'b\\'', move=True)")),
      step(3)), ProgramEntry.start)
    assertEquals(steps.turtleCommandsBefore(0), Vector.empty)
    assertEquals(steps.turtleCommandsBefore(1), Vector(TurtleCommand.fromCall(BeEntityName.fromCodeString("forward"), Seq(100.0))),
      "the program's own call square(100) draws nothing")
    assertEquals(steps.turtleCommandsBefore(3).last.stringArgs, Seq("a, 'b'"), "a text with a comma and quotes, without the keyword")
  }
}
