package it.evadid.vm.execution.python

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.vm.worker.WorkerCommands.*
import it.evadid.vm.state.ProgrammingStateTextBased
import java.time.Instant
import munit.FunSuite
import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success, Try}

class PythonProgramExecutionSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  test("Python state sends its complete source to the worker and returns captured console output") {
    val state = ProgrammingStateTextBased.fromRaw("from turtle import *\nforward(100)\nprintln(\"hai\")\n", Python)
    val expected = RunPythonResult(ujson.Obj("outcome" -> "Completed"), it.evadid.vm.execution.ProgramLogEvent.printed(Instant.EPOCH, "forward(100)\nhai\n", ""))

    given ExecutionClient = runPython.toLocalExecutionClient((request, _) => {
      assertEquals(request.code, state.toString)
      assertEquals(request.turtleCalls, it.evadid.vm.execution.python.PythonTurtleCalls.Logged)
      assert(request.captureStdout && request.captureStderr)
      Future.successful(expected)
    })

    runProgram(state).map(result => assertEquals(result, expected))
  }

  test("Python execution failures remain failed futures") {
    given ExecutionClient = runPython.toLocalExecutionClient((_, _) =>
      Future.failed(IllegalArgumentException("Python execution failed")))

    runProgram(ProgrammingStateTextBased.fromRaw("raise ValueError('bad')", Python)).transform {
      case Failure(error) => Try(assert(error.getMessage.contains("Python execution failed")))
      case Success(_) => Failure(new AssertionError("The failed execution must not succeed."))
    }
  }
}
