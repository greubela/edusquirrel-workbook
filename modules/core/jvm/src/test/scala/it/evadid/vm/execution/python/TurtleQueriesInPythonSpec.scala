package it.evadid.vm.execution.python

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.execution.turtle.{TurtleBridge, TurtleCommand}
import it.evadid.vm.execution.unittest.CPythonRuntime
import it.evadid.vm.execution.{ExecutionOutcome, ProgramLogEntry, ProgramRun, ProgramRunRequest}
import it.evadid.vm.modules.ModuleCommand
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.worker.WorkerCommands.RunProgramRequest
import munit.FunSuite

/** A program that asks where the turtle is, as Pyodide runs it: its stubs hand the calls since the last query to the
  * worker's bridge ([[TurtleBridge]]), here replaced by one that prints what it is given, and the bridge answers by the
  * interpreter's rules.
  */
class TurtleQueriesInPythonSpec extends FunSuite {
  private def state(code: String) = ProgrammingState.fromRaw(code, Python, Set(KnownDependencies.turtle))

  private def turtle(log: Seq[ProgramLogEntry]) = log.collect { case ProgramLogEntry.Module(ModuleCommand.Turtle(command), _) => command }

  test("the stubs answer a query from the calls since the last one and do not log it") {
    assume(CPythonRuntime.available)
    val bridge =
      s"""import json, sys, types
         |bridge = types.ModuleType("${TurtleBridge.module}")
         |def answer(turtle, calls, query):
         |    print(turtle, [call["call"] for call in json.loads(calls)], query)
         |    return json.dumps({"turtle": turtle + "+", "answered": 7})
         |bridge.${TurtleBridge.function} = answer
         |sys.modules[bridge.__name__] = bridge
         |""".stripMargin
    val program = "points = []\nforward(30)\nleft(90)\npoints.append((xcor(), get_y()))\nforward(round(xcor()))\nycor()\n"
    val ran = CPythonRuntime.run(RunProgramRequest(state(bridge + program), ProgramRunRequest()).python.toOption.get)
    assertEquals(PythonConsoleProgram.outcome(ran.value), ExecutionOutcome.Completed)
    val start = TurtleBridge.start
    assertEquals(ran.log.map(_.entry.message).filterNot(_.contains("->")).mkString.linesIterator.toSeq, Seq(
      s"$start ['forward', 'left'] X", s"$start+ [] Y", s"$start++ [] X", s"$start+++ ['forward'] Y"))
    assertEquals(turtle(ran.log.map(_.entry)), Seq(TurtleCommand.Forward(30.0), TurtleCommand.Left(90.0), TurtleCommand.Forward(7.0)))
  }

  test("the bridge answers as the interpreter does, query after query") {
    val moves = Seq("forward(30)\nleft(50)\n", "circle(40, 120)\npenup()\nbackward(12)\n", "sety(-20)\nhome()\nforward(5)\n")
    val interpreted = ProgramRun.of(state(moves.map(_ + "print(xcor())\nprint(ycor())\n").mkString))
    val printed = interpreted.log.entries.map(_.entry.message).filterNot(_.contains("->")).mkString.linesIterator.map(_.toDouble).toSeq
    val calls = Seq(
      """[{"call":"forward","numbers":[30]},{"call":"left","numbers":[50]}]""",
      """[{"call":"circle","numbers":[40,120]},{"call":"penup"},{"call":"backward","numbers":[12]}]""",
      """[{"call":"sety","numbers":[-20]},{"call":"home"},{"call":"forward","numbers":[5]}]""")
    val (_, answers) = calls.foldLeft((TurtleBridge.start, Seq.empty[Double])) { case ((turtle, answers), made) =>
      val x = ujson.read(TurtleBridge(turtle, made, "X"))
      val y = ujson.read(TurtleBridge(x("turtle").str, "[]", "Y"))
      (y("turtle").str, answers ++ Seq(x("answered").num, y("answered").num))
    }
    assertEquals(answers.size, printed.size)
    answers.zip(printed).foreach((answer, expected) => assertEqualsDouble(answer, expected, 1e-6))
  }
}
