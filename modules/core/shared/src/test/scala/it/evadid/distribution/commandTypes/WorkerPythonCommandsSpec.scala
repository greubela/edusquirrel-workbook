package it.evadid.distribution.commandTypes

import it.evadid.distribution.commandTypes.WorkerCommands.*
import it.evadid.vm.simulation.python.ProgramLogEvent
import java.time.Instant
import munit.FunSuite
import upickle.default.*

class WorkerPythonCommandsSpec extends FunSuite {
  test("Python requests preserve nested context, packages and execution options") {
    val request = RunPythonRequest("print('学校')", Map("data" -> ujson.Arr(1, "Grüße", ujson.Null)),
      List("numpy"), captureStdout = false, captureStderr = true)
    assertEquals(read[RunPythonRequest](write(request)), request)
    assertEquals(readBinary[RunPythonRequest](writeBinary(request)), request)
    assertEquals(read[RunPythonRequest]("{\"code\":\"6*7\"}"), RunPythonRequest("6*7"))
  }
  test("Python responses preserve output and structured results") {
    val response = RunPythonResult(ujson.Obj("answer" -> 42), ProgramLogEvent.printed(Instant.EPOCH, "hello\n", "warning\n"))
    assertEquals(read[RunPythonResult](write(response)), response)
    assertEquals(readBinary[RunPythonResult](writeBinary(response)), response)
    assert(supportedCommands.contains(runPython.name))
  }




}
