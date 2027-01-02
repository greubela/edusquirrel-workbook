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

  /** `text` after the turtle's import, in the program's first line. */
  private def turtleProgram(text: String) = ProgramFixtures.python("from turtle import *\n" + text)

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

  /** A run without the lines, which a converted program's Python has of its own. */
  private def shown(run: (Seq[(TurtleCommand[Double], Option[Int])], ExecutionOutcome)) = run._1.map(_._1.args) -> run._2

  private val python =
    """seite = 30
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
    val state = turtleProgram(python)
    val (commands, outcome) = inPython(state, call("zeichneKurve"))
    assertEquals(outcome, ExecutionOutcome.Completed)
    assertEquals(commands.map(_._2), Seq(15, 17, 15, 17, 15, 20).map(Some(_)))
    assertEquals(commands.map(_._1.args), Seq(List(46.0), List(101.0), List(47.0), List(101.0), List(48.0), List(-60.0)))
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
    val converted = turtleProgram("teil = 3\ndef koch(laenge, tiefe):\n    for i in range(tiefe + 1):\n        forward(laenge / teil)\n\nforward(1)\nkoch(3, 1)\n").toSnapStructured
    Seq(java, converted).foreach { state =>
      val expected = Seq.fill(3)(List(30.0)) -> ExecutionOutcome.Completed
      assertEquals(shown(onInterpreter(state, call("koch"))), expected)
      assertEquals(shown(inPython(state, call("koch"))), expected)
    }
  }

  test("a run from a call the program cannot answer: no such function, too few parameters, a variable only the startup sets") {
    val state = turtleProgram("weite = max(1, 2)\ndef eng(a):\n    forward(a)\ndef weit(a, b):\n    forward(weite)\n")
    assert(RunProgramRequest(state, call("fehlt")).python.left.exists(_.contains("does not define fehlt")))
    def error(function: String) = inPython(state, call(function))._2 match {
      case ExecutionOutcome.Failed(traceback) => PythonConsoleProgram.programError(traceback, Set("main.py")).getOrElse("")
      case other => fail(other.toString)
    }
    assert(error("eng").startsWith("TypeError"), error("eng"))
    assert(error("weit").contains("line 6") && error("weit").contains("NameError"), error("weit"))
  }

  /** What the call of `koch(90, 2)` draws: the same in both engines. */
  private def drawnByBoth(state: ProgrammingState): Seq[Seq[Double]] = {
    val (commands, outcome) = inPython(state, call("koch"))
    assertEquals(outcome, ExecutionOutcome.Completed)
    assertEquals(onInterpreter(state, call("koch")), commands -> outcome)
    commands.map(_._1.args)
  }

  test("script statements on one line, after a comment, are left out together") {
    assertEquals(drawnByBoth(turtleProgram(
      "x = 3; forward(1)\n# nach Hause\npenup(); goto(0,\n  0); left(4)  # fertig\ndef koch(a, b):\n    forward(x)\n")), Seq(List(3.0)))
  }

  test("a definition after the startup's first statement counts, also where it replaces one or needs a name before it") {
    def koch(before: String, head: String = "def koch(a, b):", body: String = "forward(b)") =
      drawnByBoth(turtleProgram(s"$before\n$head\n    $body\n"))
    assertEquals(koch("def koch(a, b):\n    forward(7)\nkoch(90, 1)"), Seq(List(2.0)))
    assertEquals(koch("n = int(input())", "def koch(a: int, b: int):"), Seq(List(2.0)))
    assertEquals(koch("seite = 40\nprint(seite)\nhalb = seite / 2", body = "forward(halb)"), Seq(List(20.0)))
    // Decorators and default values have no shared form, so only Python runs such a function.
    Seq("from functools import lru_cache\nforward(1)\n@lru_cache(maxsize=None)\ndef koch(a, b):\n    forward(b)\n",
      "limit = 2\nprint(limit)\ndef koch(a, b, top=limit):\n    forward(top)\n").foreach(text =>
      assertEquals(inPython(turtleProgram(text), call("koch"))._1.map(_._1.args), Seq(List(2.0)), text))
    // What only the startup can compute stays out, with what is defined by it.
    assertEquals(koch("n = int(input())\ndoppelt = n * 2\ndef anders(x=doppelt):\n    pass"), Seq(List(2.0)))
  }

  test("a module variable the interpreter cannot compute fails only where it is used") {
    val colour = "farbe = (255, 0, 0)\nname = f\"{1}\"\n"
    assertEquals(drawnByBoth(turtleProgram(colour + "def koch(a, b):\n    forward(b)\n")), Seq(List(2.0)))
    assert(onInterpreter(turtleProgram(colour + "def koch(a, b):\n    forward(farbe)\n"), call("koch"))._2.toString.contains("(255, 0, 0)"))
    // So does one whose computing raises an error a program could catch. Python stops at its definition.
    assertEquals(shown(onInterpreter(turtleProgram("kaputt = 1 // 0\ndef koch(a, b):\n    forward(b)\n"), call("koch"))),
      Seq(List(2.0)) -> ExecutionOutcome.Completed)
    val java = ProgramFixtures.java("import java.util.Random;\npublic class Z {\n  static Random zufall = new Random();\n  static int teile = 3;\n  static void koch(double a, int b) { Turtle.forward(a / teile); }\n}\n")
    Seq(onInterpreter(java, call("koch")), inPython(java, call("koch"))).foreach(run =>
      assertEquals(shown(run), Seq(List(30.0)) -> ExecutionOutcome.Completed))
  }

  test("a run calls functions of the module and static methods, neither methods of objects nor nested functions") {
    Seq(turtleProgram("class Box:\n    def koch(self, a, b):\n        forward(b)\n"),
      turtleProgram("def aussen():\n    def koch(a, b):\n        forward(b)\n"),
      ProgramFixtures.java("public class Z {\n  void koch(double a, int b) { Turtle.forward(b); }\n}\n")).foreach { state =>
      assert(RunProgramRequest(state, call("koch")).python.left.exists(_.contains("does not define koch")))
      assert(onInterpreter(state, call("koch"))._2.toString.contains("does not define koch"))
    }
  }
}
