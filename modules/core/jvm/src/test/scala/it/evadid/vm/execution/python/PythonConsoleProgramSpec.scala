package it.evadid.vm.execution.python

import it.evadid.vm.state.ProgramFixtures

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.{ExecutionModule, ExecutionRecording, ProgrammingStateConverter}
import it.evadid.vm.conversion.layer.PipelineResult
import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ModuleIdPathBased, SourceKind, TextBasedProgramModule}
import it.evadid.vm.execution.{ExecutionLimits, ExecutionOutcome, ProgramFile, ProgramLine, ProgramLogEntry, ProgramLogKind, ProgramRun, RunnableProgram}
import it.evadid.vm.modules.ModuleCommand
import it.evadid.vm.worker.WorkerCommands.RunPythonRequest
import it.evadid.vm.state.ProgrammingStateTextBased
import it.evadid.vm.execution.unittest.CPythonRuntime
import munit.FunSuite


/** The traced console program in a local CPython as the worker runs it ([[CPythonRuntime]]): its log holds the calls
  * in the order they happen, between the program's printed lines.
  */
class PythonConsoleProgramSpec extends FunSuite {
  /** Python as written, one file `main.py`, as execution Python. */
  private def written(source: String): PipelineResult[ExecutionModule] =
    ProgrammingStateConverter.executionModule(Vector(ProgramFile("main.py", source, Some("main"))))

  private def run(source: String): Seq[String] = run(written(source).orThrow)

  /** The run's log as lines, `out`, `call` and `module` (a module call as the log shows it), then how it ended
    * where it did not complete.
    */
  private def run(module: ExecutionModule, limits: ExecutionLimits = ExecutionLimits(), recordCalls: Boolean = true): Seq[String] = {
    assume(CPythonRuntime.available, "python3 is not installed")
    val result = CPythonRuntime.run(RunPythonRequest(files = module.files, prelude = module.prelude, turtleCalls = PythonTurtleCalls.Traced, limits = limits,
      recordCalls = recordCalls))
    val lines = result.log.map(event => event.entry match {
      case ProgramLogEntry.Module(ModuleCommand.Turtle(_), _) => "module " + event.message
      case ProgramLogEntry.Call(text) => "call " + text
      case _ => s"${if event.kind == ProgramLogKind.Output then "out" else "err"} ${event.message.replace("\n", "\\n")}"
    })
    lines ++ (PythonConsoleProgram.outcome(result.value) match {
      case ExecutionOutcome.Completed => Nil
      case ExecutionOutcome.Failed(traceback) => Seq("error " + traceback.linesIterator.toSeq.last.takeWhile(_ != ':'))
      case other => Seq(other.toString)
    })
  }

  test("a library's file gives its functions by every form of import, and only a program using it gets it") {
    Seq("from workbook_helper import *\nprint(index_of([1, 2], 2))", "import workbook_helper as w\nprint(w.index_of([1, 2], 2))")
      .foreach(source => assertEquals(run(source), Seq("out 1", "out \\n"), source))
    assertEquals(written("print(1)").orThrow.prelude.contains("urllib"), false)
  }

  test("calls of the program's own functions, methods and constructors are logged in order with their arguments; module calls as their recorded call") {
    val forward = "module Turtle -> forward(100)"
    val log = run(
      """import turtle
        |class Box:
        |    def __init__(self, size):
        |        self.size = size
        |    def __repr__(self):
        |        return "Box"
        |    def grow(self, by, *, twice=False):
        |        self.size += by
        |        return self
        |    @classmethod
        |    def unit(cls):
        |        return cls(1)
        |def square(length):
        |    for _ in range(2):
        |        turtle.forward(length)
        |def countdown(n):
        |    if n > 0:
        |        countdown(n - 1)
        |print("start")
        |square(100)
        |Box(2).grow(3, twice=True)
        |Box.unit()
        |countdown(2)
        |values = [x * 2 for x in range(3)]
        |sorted(values, key=lambda v: -v)
        |print("end")
        |""".stripMargin)
    assertEquals(log, Seq(
      "out start", "out \\n",
      "call square(100)", forward, forward,
      "call Box(2)", "call Box -> grow(3, True)",
      "call Box -> unit()", "call Box(1)",
      "call countdown(2)", "call countdown(1)", "call countdown(0)",
      "out end", "out \\n"))
  }

  test("a converted program's turtle calls go to the recording stubs its import reaches") {
    val java = ProgramFixtures.java(
      "class Main { public static void main(String[] args) { for (int i = 0; i < 2; i++) { Turtle.forward(10); } Turtle.turnLeft(90); } }")
    val module = RunnableProgram.of(java).execution.fold(fail(_), identity)
    assert(module.files.exists(_.text.contains("import turtle\n")), module.files)
    val forward = "module Turtle -> forward(10)"
    assertEquals(run(module), Seq("call main()", forward, forward, "module Turtle -> left(90)"))
  }

  test("generators, special methods other than constructors, and the wrapper's own helpers are not logged") {
    val log = run(
      """class Pair:
        |    def __init__(self):
        |        self.items = [1, 2]
        |    def __iter__(self):
        |        return iter(self.items)
        |    def __eq__(self, other):
        |        return True
        |def numbers():
        |    yield 1
        |    yield 2
        |total = sum(numbers())
        |pair = Pair()
        |print(list(pair) == [1, 2], pair == pair, total)
        |""".stripMargin)
    assertEquals(log, Seq("call Pair()", "out True", "out  ", "out True", "out  ", "out 3", "out \\n"))
  }

  test("tracing ends with the program, also when it fails") {
    val log = run("def boom():\n    raise ValueError('x')\nboom()\nprint('never')\n")
    assertEquals(log, Seq("call boom()", "error ValueError"))
  }

  test("the traceback of a failing program reduces to the program's frames and its error") {
    assume(CPythonRuntime.available, "python3 is not installed")
    val module = written("import turtle\ndef main():\n    turtle.forward(1)\n    my_test()\n\nmain()\n").orThrow
    val result = CPythonRuntime.run(RunPythonRequest(files = module.files, prelude = module.prelude, turtleCalls = PythonTurtleCalls.Traced))
    PythonConsoleProgram.outcome(result.value) match {
      case ExecutionOutcome.Failed(traceback) =>
        assertEquals(PythonConsoleProgram.programError(traceback, Set("main.py")), Some(
          """  File "main.py", line 6, in <module>
            |  File "main.py", line 4, in main
            |NameError: name 'my_test' is not defined""".stripMargin), traceback)
      case other => fail(s"The program must fail: $other")
    }
  }

  test("a run counts what it writes and the calls it records against its limits, not its lines") {
    val module = written("import turtle\nn = 0\nwhile n < 5000:\n    n += 1\nfor _ in range(3):\n    turtle.forward(1)\n").orThrow
    assertEquals(run(module, ExecutionLimits(maxSteps = 10, maxCommands = 2)).last, "LimitExceeded")
    assertEquals(run(module, ExecutionLimits(maxSteps = 10)).last, "module Turtle -> forward(1)", "lines are not counted")
    val printing = written("print('x' * 50)\n").orThrow
    assertEquals(run(printing, ExecutionLimits(maxOutput = 20)), Seq("LimitExceeded"))
  }

  test("every run counts the program's calls against its limit, only a run that records them logs them; the log is never shortened") {
    val recursive = written("def f(n):\n    return n if n < 2 else f(n - 1) + f(n - 2)\nprint(f(15))\n").orThrow
    assertEquals(run(recursive, recordCalls = false), Seq("out 610", "out \\n"), "without recordCalls a recursion within its limit runs untraced")
    assertEquals(run(recursive, ExecutionLimits(maxCalls = 100), recordCalls = false), Seq("LimitExceeded"), "its calls are counted all the same")
    assertEquals(run(recursive, ExecutionLimits(maxCalls = 100)).last, "LimitExceeded")
    assertEquals(run(recursive, ExecutionLimits(maxCalls = 100)).count(_.startsWith("call ")), 100)
    val printing = written("for i in range(3000):\n    print(i)\n").orThrow
    val lines = run(printing)
    assertEquals(lines.size, 6000, "each number and its line break, none dropped")
    assertEquals(lines.take(2), Seq("out 0", "out \\n"))
  }

  test("a module call carries the program's line that made it, also from inside a function; the static run the same") {
    assume(CPythonRuntime.available, "python3 is not installed")
    val source = "import turtle\ndef side():\n    turtle.forward(10)\n\nside()\nturtle.left(90)\n"
    val module = written(source).orThrow
    val result = CPythonRuntime.run(RunPythonRequest(files = module.files, prelude = module.prelude, turtleCalls = PythonTurtleCalls.Traced))
    def sites(entries: Seq[ProgramLogEntry]) = entries.collect { case ProgramLogEntry.Module(ModuleCommand.Turtle(_), site) => site }
    assertEquals(sites(result.log.map(_.entry)), Seq(Some(ProgramLine("main.py", 3)), Some(ProgramLine("main.py", 6))))
    val static = ProgramRun.of(ProgramFixtures.python(source))
    assertEquals(sites(static.log.entries.map(_.entry)), Seq(Some(ProgramLine("main.py", 3)), Some(ProgramLine("main.py", 6))))
    val saved = ProgramLogEntry.Module(ModuleCommand.Turtle(it.evadid.vm.execution.turtle.TurtleCommand.Forward(10)), Some(ProgramLine("main.py", 3)))
    assertEquals(upickle.default.read[ProgramLogEntry](upickle.default.write(saved)), saved)
  }

  test("Python of several modules runs as written: definition modules first, one namespace that imports between them reach, each file's lines and frames its own") {
    assume(CPythonRuntime.available, "python3 is not installed")
    def python(path: String, text: String) =
      TextBasedProgramModule(ModuleIdPathBased(path), ModuleFormat(SourceKind.PythonModule, ModuleEncoding.Source), text)
    val main = "from Circle import Circle\nimport Circle as shapes\n\ndef main():\n    c = Circle(40)\n    c.draw()\n    print(Square().side, shapes.Circle is Circle)\n    c.fail()\n\nmain()\n"
    val circle = "import turtle\n\nclass Circle:\n    def __init__(self, r):\n        self.r = r\n\n    def draw(self):\n        turtle.forward(self.r)\n\n    def fail(self):\n        return missing\n"
    val square = "class Square:\n    side = 2\n"
    val state = ProgrammingStateTextBased(Vector(python("main.py", main), python("Circle.py", circle), python("shapes/Square.py", square)),
      KnownDependencies.libraries)
    assert(RunnableProgram.runsAsWritten(state))
    val files = RunnableProgram.of(state).python.fold(fail(_), identity)
    assertEquals(files.map(_.name), Vector("Circle.py", "shapes/Square.py", "main.py"), "the modules of definitions only first")
    val module = RunnableProgram.of(state).execution.fold(fail(_), identity)
    val result = CPythonRuntime.run(RunPythonRequest(files = module.files, prelude = module.prelude, turtleCalls = PythonTurtleCalls.Traced))
    assertEquals(result.log.map(_.entry).collect { case ProgramLogEntry.Module(ModuleCommand.Turtle(_), site) => site },
      Seq(Some(ProgramLine("Circle.py", 8))))
    assertEquals(result.stdout, "2 True\n")
    PythonConsoleProgram.outcome(result.value) match {
      case ExecutionOutcome.Failed(traceback) =>
        assertEquals(PythonConsoleProgram.programError(traceback, RunnableProgram.writtenFiles(state)), Some(
          """  File "main.py", line 10, in <module>
            |  File "main.py", line 8, in main
            |  File "Circle.py", line 11, in fail
            |NameError: name 'missing' is not defined""".stripMargin), traceback)
      case other => fail(s"The program must fail: $other")
    }
  }
}
