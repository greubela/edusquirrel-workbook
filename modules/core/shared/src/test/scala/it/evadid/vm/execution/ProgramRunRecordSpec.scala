package it.evadid.vm.execution

import it.evadid.vm.execution.python.{ProgramStep, PythonConsoleProgram}
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.vm.naming.BeEntityName
import munit.FunSuite

import java.time.Instant

class ProgramRunRecordSpec extends FunSuite {
  private val at = Instant.EPOCH
  private val stepped = ProgramRunRequest(recordSteps = true)

  private def call(text: String) = ProgramLogEvent(at, ProgramLogKind.Call, ProgramLogEntry.callMessage(PythonConsoleProgram.turtleReceiver, text))

  private def step(line: Int, log: ProgramLogEvent*) = ProgramStep(line, Vector.empty, log.toVector)

  test("the turtle commands before a step are the traced turtle calls of the steps before it, decoded as the interpreter decodes them") {
    val run = ProgramRunRecord.Stepped(stepped, steps = Vector(
      step(1, call("forward(100)"), ProgramLogEvent(at, ProgramLogKind.Call, "square(100)")),
      step(2, call("write('a, \\'b\\'', move=True)")),
      step(3)))
    assertEquals(run.turtleCommandsBefore(0), Vector.empty)
    assertEquals(run.turtleCommandsBefore(1), Vector(TurtleCommand.fromCall(BeEntityName.fromCodeString("forward"), Seq(100.0))),
      "the program's own call square(100) draws nothing")
    assertEquals(run.turtleCommandsBefore(3).last.stringArgs, Seq("a, 'b'"), "a text with a comma and quotes, without the keyword")
    assertEquals(run.commands(it.evadid.vm.modules.BeModules.Turtle).size, 2, "the whole log holds every turtle command")
  }

  test("a stepped log assigns what follows a step to it and what precedes the first step to the start") {
    val printed = ProgramLogEvent(at, ProgramLogKind.Output, "hi\n")
    val first = ProgramStep(1, Vector.empty)
    val log = Vector(printed, ProgramLogEvent(at, ProgramLogEntry.Step(first)), call("forward(10)"))
    val run = ProgramRunRecord.of(stepped, log)
    assertEquals(run, ProgramRunRecord.Stepped(stepped, ExecutionOutcome.Completed, Vector(printed), Vector(first.copy(log = Vector(call("forward(10)"))))))
    assertEquals(ProgramRunRecord.of(ProgramRunRequest(), log).log.entries, log, "a console run keeps its log as it arrived")
  }
}
