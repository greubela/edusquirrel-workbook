package it.evadid.vm.execution.python

import it.evadid.core.datastructures.language.AppLanguage.ArduinoC
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.execution.unittest.{BeTestResult, CPythonRuntime, ProgramTest, TestFailure}
import it.evadid.vm.execution.{ModuleInputs, ProgramEntry, ProgramLogEntry, ProgramRun, ProgramRunRecord, ProgramRunRequest, RunnableProgram}
import it.evadid.vm.modules.{ArduinoCommand, ModuleCommand}
import it.evadid.vm.worker.WorkerCommands.RunProgramRequest
import munit.FunSuite

import scala.concurrent.ExecutionContext

/** A sketch in Python, as Pyodide runs it (here a local CPython, [[CPythonRuntime]]): its Arduino calls go to the
  * recording stubs, which log the same commands as the interpreter and answer reads from the run's inputs; unit tests
  * give pins values with `pins=` and see the calls as rows of `"commands"`.
  */
class ArduinoInPythonSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  override def munitIgnore: Boolean = !CPythonRuntime.available

  private val sketch =
    """const int SENSOR_PIN = A0;
      |const int PUMP_PIN = 8;
      |
      |void setup() {
      |    Serial.begin(9600);
      |    pinMode(PUMP_PIN, OUTPUT);
      |}
      |
      |int messen() {
      |    digitalWrite(2, HIGH);
      |    delay(10);
      |    int wert = analogRead(SENSOR_PIN);
      |    digitalWrite(2, LOW);
      |    return wert;
      |}
      |
      |void giessen() {
      |    digitalWrite(PUMP_PIN, HIGH);
      |    delay(2000);
      |    digitalWrite(PUMP_PIN, LOW);
      |}
      |
      |void loop() {
      |    if (messen() < 400) {
      |        giessen();
      |    }
      |    Serial.println(messen() + millis());
      |}""".stripMargin

  private val state = ProgrammingStateConverter.readState(sketch, ArduinoC).orThrow

  private def arduino(log: Seq[ProgramLogEntry]) = log.collect { case ProgramLogEntry.Module(ModuleCommand.Arduino(command), _) => command }

  test("a sketch run in Python logs the interpreter's Arduino commands, its reads answering the run's inputs in order") {
    val request = ProgramRunRequest(inputs = ModuleInputs.none.withValues("Arduino", "A0", Vector(300, 700)))
    val python = RunProgramRequest(state, request).python.toOption.get
    val ran = CPythonRuntime.run(python)
    assertEquals(PythonConsoleProgram.outcome(ran.value), it.evadid.vm.execution.ExecutionOutcome.Completed)
    val static = ProgramRun.of(state, request)
    assertEquals(arduino(ran.log.map(_.entry)), arduino(static.log.entries.map(_.entry)))
    assert(arduino(ran.log.map(_.entry)).contains(ArduinoCommand("analogRead", Seq(14), Some(700))))
    assertEquals(ran.log.map(_.entry.message).filterNot(_.contains("->")).mkString, "2720\n")
  }

  private def unitTest(code: String) = ProgramTest(code, sharedProgram = true, observeInvocation = true).run(state, CPythonRuntime.client)

  test("a unit test gives pins values and sees the Arduino calls as rows of commands") {
    val tests =
      """assert run_function("giessen")["commands"] == [["digitalWrite", 8, 1], ["delay", 2000], ["digitalWrite", 8, 0]]
        |assert run_function("messen", pins={"A0": [300]})["value"] == 300
        |assert run_function("messen", pins={"A0": 512})["commands"] == [["digitalWrite", 2, 1], ["delay", 10], ["analogRead", 14], ["digitalWrite", 2, 0]]
        |assert [command[0] for command in run_program(pins={"A0": [300, 700]})["commands"]].count("digitalWrite") == 6""".stripMargin
    unitTest(tests).map(result => assertEquals(result.result, BeTestResult.Passed))
  }

  test("a failed test's run holds the pins it gave, so it can be run again") {
    unitTest("""assert run_function("messen", pins={"A0": [300]})["value"] == 301""").map { result =>
      assertEquals(result.result, BeTestResult.Failed(TestFailure.Assertion))
      val inputs = ModuleInputs.none.withValues("Arduino", "A0", Vector(300))
      assertEquals(result.testInvocation.map(_.inputs), Some(inputs))
      assertEquals(result.run.map(_.request), Some(ProgramRunRequest(ProgramEntry.call("messen"), result.run.get.request.limits, inputs = inputs)))
    }
  }
}
