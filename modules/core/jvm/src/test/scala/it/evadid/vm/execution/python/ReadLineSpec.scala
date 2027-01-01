package it.evadid.vm.execution.python

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.execution.unittest.{BeTestResult, CPythonRuntime, ProgramTest}
import it.evadid.vm.execution.{ExecutionOutcome, ModuleInputs, ProgramRun, ProgramRunRequest}
import it.evadid.vm.worker.WorkerCommands.RunProgramRequest
import munit.FunSuite

import scala.concurrent.ExecutionContext

/** `input()` reads the run's lines, one per call, after writing its prompt, in the interpreter as in Python (here a
  * local CPython, [[CPythonRuntime]]); reading past the last line fails the run. Java reads through
  * `WorkbookHelper.readLine`; Snap does not read input.
  */
class ReadLineSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val program =
    """tag = input("Gib hier einen Wochentag ein:")
      |if tag == "Samstag":
      |    print("Wochenende!")
      |else:
      |    print("Noch ein Arbeitstag.")
      |print(input())""".stripMargin

  private val state = ProgrammingStateConverter.readState(program, Python).orThrow

  private def request(lines: String*) = ProgramRunRequest(inputs = ModuleInputs(lines = lines.toVector))

  test("the interpreter answers each input() with the next line, after its prompt") {
    val run = ProgramRun.of(state, request("Samstag", "Ende"))
    assertEquals(run.outcome, ExecutionOutcome.Completed)
    assertEquals(run.log.entries.map(_.entry.message).mkString, "Gib hier einen Wochentag ein:Wochenende!\nEnde\n")
  }

  test("the interpreter fails a run that reads past its last line") {
    assertEquals(ProgramRun.of(state, request("Montag")).outcome, ExecutionOutcome.Failed(ModuleInputs.endOfInput))
  }

  test("Python reads the same lines and fails with EOFError past the last one") {
    assume(CPythonRuntime.available)
    val ran = CPythonRuntime.run(RunProgramRequest(state, request("Samstag", "Ende")).python.toOption.get)
    assertEquals(PythonConsoleProgram.outcome(ran.value), ExecutionOutcome.Completed)
    assertEquals(ran.log.map(_.entry.message).mkString, "Gib hier einen Wochentag ein:Wochenende!\nEnde\n")
    val short = CPythonRuntime.run(RunProgramRequest(state, request("Montag")).python.toOption.get)
    assert(PythonConsoleProgram.outcome(short.value).toString.contains("EOFError"))
  }

  test("both catch the end of the input like any error, with its message") {
    val caught = ProgrammingStateConverter.readState("try:\n    print(input(\"Name?\"))\nexcept Exception as e:\n    print(str(e))\n", Python).orThrow
    val expected = "Name?" + ModuleInputs.endOfInput + "\n"
    val run = ProgramRun.of(caught, request())
    assertEquals(run.log.entries.map(_.entry.message).mkString -> run.outcome, expected -> ExecutionOutcome.Completed)
    assume(CPythonRuntime.available)
    val ran = CPythonRuntime.run(RunProgramRequest(caught, request()).python.toOption.get)
    assertEquals(ran.log.map(_.entry.message).mkString -> PythonConsoleProgram.outcome(ran.value), expected -> ExecutionOutcome.Completed)
  }

  test("a unit test gives a run its input's lines") {
    assume(CPythonRuntime.available)
    val tests =
      """assert run_program(lines=["Samstag", "Ende"])["output"] == "Gib hier einen Wochentag ein:Wochenende!\nEnde\n"
        |assert run_program(lines=["Montag", "x"])["output"].endswith("Arbeitstag.\nx\n")""".stripMargin
    ProgramTest(tests, sharedProgram = true).run(state, CPythonRuntime.client).map(result => assertEquals(result.result, BeTestResult.Passed))
  }

  test("Java writes input() as WorkbookHelper.readLine and reads it back") {
    val java = ProgrammingStateConverter.convertToLanguage(state, Java).orThrow
    assert(java.toString.contains("""tag = WorkbookHelper.readLine("Gib hier einen Wochentag ein:");"""), java.toString)
    assert(java.toString.contains("""System.out.println(WorkbookHelper.readLine(""));"""), java.toString)
    val back = ProgrammingStateConverter.convertToLanguage(java, Python).orThrow.toString
    assert(back.contains("""tag = input("Gib hier einen Wochentag ein:")""") && back.contains("print(input())"), back)
    assertEquals(ProgramRun.of(java, request("Montag", "x")).log.entries.map(_.entry.message).mkString,
      "Gib hier einen Wochentag ein:Noch ein Arbeitstag.\nx\n")
  }

  test("Snap does not read input") {
    assert(ProgrammingStateConverter.convertToLanguage(state, SnapLanguage).toOption.isEmpty)
  }
}
