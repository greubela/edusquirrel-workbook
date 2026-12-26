package it.evadid.vm.execution.python

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.{ExecutionModule, ExecutionRecording, ProgrammingStateConverter}
import it.evadid.vm.execution.RunnableProgram
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.execution.unittest.CPythonRuntime
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files

/** The traced console program in a local CPython; a stand-in for the JavaScript trace module records the calls in
  * the order they happen, between the program's printed lines.
  */
class PythonConsoleProgramSpec extends FunSuite {
  private def run(source: String): Seq[String] = run(ProgrammingStateConverter.executionModule(source).orThrow)

  private def run(module: ExecutionModule): Seq[String] = {
    assume(CPythonRuntime.available, "python3 is not installed")
    val program = PythonConsoleProgram.wrap(module.source, module.prelude, PythonTurtleCalls.Traced).linesIterator.map("    " + _).mkString("\n")
    val harness =
      s"""import sys, types, io
log = []
class Out(io.TextIOBase):
    def write(self, text):
        if text: log.append("out " + text)
        return len(text)
sys.stdout = Out()
console = types.ModuleType("${PythonConsoleProgram.traceModule}")
console.call = lambda receiver, call: log.append("call " + (receiver + " -> " + call if receiver else call))
console.module = lambda call: log.append("module " + call)
sys.modules["${PythonConsoleProgram.traceModule}"] = console
try:
$program
except Exception as error:
    log.append("error " + type(error).__name__)
sys.__stdout__.write("\\n".join(line.replace("\\n", "\\\\n") for line in log))
"""
    val script = Files.createTempFile("console-program", ".py")
    try {
      Files.writeString(script, harness)
      val process = new ProcessBuilder("python3", "-I", script.toString).redirectErrorStream(true).start()
      val output = new String(process.getInputStream.readAllBytes(), UTF_8)
      assertEquals(process.waitFor(), 0, output)
      output.linesIterator.toSeq
    } finally Files.deleteIfExists(script)
  }

  test("calls of the program's own functions, methods and constructors are logged in order with their arguments; module calls as their recorded call") {
    val forward = """module {"call": "forward", "numbers": [100.0], "texts": []}"""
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
    assertEquals(PythonModuleStubs.entry(forward.stripPrefix("module ")).kind, it.evadid.vm.execution.ProgramLogKind.Call)
    assertEquals(PythonModuleStubs.entry(forward.stripPrefix("module ")).message, "Turtle -> forward(100)")
  }

  test("a converted program's turtle calls go to the recording stubs, written at their call sites") {
    val java = ProgrammingState.fromRaw(
      "class Main { public static void main(String[] args) { for (int i = 0; i < 2; i++) { Turtle.forward(10); } Turtle.turnLeft(90); } }",
      Java, KnownDependencies.libraries)
    val module = RunnableProgram.of(java).execution.fold(fail(_), identity)
    assert(module.source.contains(s"${ExecutionRecording.module}.forward("), module.source)
    val forward = """module {"call": "forward", "numbers": [10.0], "texts": []}"""
    assertEquals(run(module), Seq("call main()", forward, forward, """module {"call": "left", "numbers": [90.0], "texts": []}"""))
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

  test("the traceback of a failing program, as Python prints it, reduces to the program's frames and its error") {
    assume(CPythonRuntime.available, "python3 is not installed")
    val module = ProgrammingStateConverter.executionModule("import turtle\ndef main():\n    turtle.forward(1)\n    my_test()\n\nmain()\n").orThrow
    val program = PythonConsoleProgram.wrap(module.source, module.prelude, PythonTurtleCalls.Traced)
    val script = Files.createTempFile("failing-console-program", ".py")
    try {
      Files.writeString(script,
        s"""import sys, types
console = types.ModuleType("${PythonConsoleProgram.traceModule}")
console.call = lambda receiver, call: None
console.module = lambda call: None
sys.modules["${PythonConsoleProgram.traceModule}"] = console
$program""")
      val process = new ProcessBuilder("python3", "-I", script.toString).start()
      val traceback = new String(process.getErrorStream.readAllBytes(), UTF_8)
      assertEquals(process.waitFor(), 1, traceback)
      assert(traceback.contains("__edusquirrel_run_program"), traceback)
      assertEquals(PythonConsoleProgram.programError(traceback, frames = true), Some(
        """  File "<workbook>", line 6, in <module>
          |  File "<workbook>", line 4, in main
          |NameError: name 'my_test' is not defined""".stripMargin), traceback)
    } finally Files.deleteIfExists(script)
  }
}
