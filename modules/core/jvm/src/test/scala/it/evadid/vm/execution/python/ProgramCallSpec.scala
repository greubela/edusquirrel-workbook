package it.evadid.vm.execution.python

import it.evadid.vm.execution.{ExecutionOutcome, ProgramEntry, ProgramLogEntry, ProgramRun, ProgramRunRequest, ProgramValue}
import it.evadid.vm.execution.unittest.CPythonRuntime
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.vm.modules.ModuleCommand
import it.evadid.vm.state.{ProgramFixtures, ProgrammingState}
import it.evadid.vm.worker.WorkerCommands.RunProgramRequest
import munit.FunSuite

/** Runs that start at a call ([[ProgramEntry.Call]]) in both engines: what the function draws and where, without the
  * startup code, with the module variables it reads.
  */
class ProgramCallSpec extends FunSuite {
  private def call(function: String) = ProgramRunRequest(ProgramEntry.call(function, ProgramValue.Number(90), ProgramValue.Integer(2)))

  /** What a run records: its turtle commands, each with its line, and how it ended. */
  private def inPython(state: ProgrammingState, run: ProgramRunRequest) = {
    assume(CPythonRuntime.available, "python3 is not installed")
    val result = CPythonRuntime.run(RunProgramRequest(state, run).python.fold(fail(_), identity))
    drawn(result.log.map(_.entry)) -> PythonConsoleProgram.outcome(result.value)
  }

  private def onInterpreter(state: ProgrammingState, run: ProgramRunRequest) = {
    val record = ProgramRun.of(state, run)
    drawn(record.log.entries.map(_.entry)) -> record.outcome
  }

  private def drawn(log: Seq[ProgramLogEntry]) = log.collect { case ProgramLogEntry.Module(ModuleCommand.Turtle(command), site) => command -> site.map(_.line) }

  private val python =
    """import math
      |seite = 30
      |rand = -seite * 2
      |zahl = 0
      |namen = ["a", "b"]
      |
      |forward(1)
      |anzahl = int(input())
      |doppelt = anzahl * 2
      |for i in range(3): left(i); forward(2)
      |
      |def zeichneKurve(laenge, tiefe):
      |    global zahl
      |    zahl = zahl + 1
      |    forward(laenge / 2 + zahl)
      |    if tiefe > 0:
      |        right(seite + len(namen))
      |        zeichneKurve(laenge, tiefe - 1)
      |    else:
      |        forward(rand)
      |
      |def main():
      |    zeichneKurve(5, 1)
      |
      |seite = 99
      |if __name__ == "__main__":
      |    main()
      |while True:
      |    pass
      |""".stripMargin

  test("Python as written: both engines run the function after the definitions, at the program's lines, without its startup") {
    val state = ProgramFixtures.python(python)
    val (commands, outcome) = inPython(state, call("zeichneKurve"))
    assertEquals(outcome, ExecutionOutcome.Completed)
    assertEquals(commands.map(_._2), Seq(15, 17, 15, 17, 15, 20).map(Some(_)))
    assertEquals(commands.map(_._1.args), Seq(List(46.0), List(32.0), List(47.0), List(32.0), List(48.0), List(-60.0)))
    assertEquals(onInterpreter(state, call("zeichneKurve")), commands -> outcome)
  }

  test("a converted program: a static method with its class's fields, of overloads the one taking as many values") {
    val java = ProgramFixtures.java(
      """public class Zeichnung {
        |    static int teile = 3;
        |    static void koch(double laenge) { Turtle.left(1); }
        |    static void koch(double laenge, int tiefe) {
        |        Turtle.forward(laenge / teile);
        |        if (tiefe > 0) { koch(laenge, tiefe - 1); }
        |    }
        |    public static void main(String[] args) { Turtle.forward(1); koch(270, 3); }
        |}
        |""".stripMargin)
    val converted = ProgramFixtures.python("teil = 3\ndef koch(laenge, tiefe):\n    for i in range(tiefe + 1):\n        forward(laenge / teil)\n\nforward(1)\nkoch(3, 1)\n").toSnapStructured
    Seq(java, converted).foreach { state =>
      val expected = Seq.fill(3)(List(30.0)) -> ExecutionOutcome.Completed
      def shown(run: (Seq[(TurtleCommand[Double], Option[Int])], ExecutionOutcome)) = run._1.map(_._1.args) -> run._2
      assertEquals(shown(onInterpreter(state, call("koch"))), expected)
      assertEquals(shown(inPython(state, call("koch"))), expected)
    }
  }

  test("a run from a call the program cannot answer: no such function, too few parameters, a variable only the startup sets") {
    val state = ProgramFixtures.python("weite = max(1, 2)\ndef eng(a):\n    forward(a)\ndef weit(a, b):\n    forward(weite)\n")
    assert(RunProgramRequest(state, call("fehlt")).python.left.exists(_.contains("does not define fehlt")))
    def error(function: String) = inPython(state, call(function))._2 match {
      case ExecutionOutcome.Failed(traceback) => PythonConsoleProgram.programError(traceback, Set("main.py")).getOrElse("")
      case other => fail(other.toString)
    }
    assert(error("eng").startsWith("TypeError"), error("eng"))
    assert(error("weit").contains("line 5") && error("weit").contains("NameError"), error("weit"))
  }
}
