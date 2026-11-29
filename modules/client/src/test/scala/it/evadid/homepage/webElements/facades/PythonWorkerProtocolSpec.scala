package it.evadid.homepage.webElements.facades


import com.raquo.airstream.state.Var
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.distribution.clients.PythonExecutionClient
import it.evadid.distribution.commandTypes.WorkerCommands.*
import it.evadid.distribution.formats.WorkerExecutionProtocol.{Request, Response}
import it.evadid.distribution.formats.ExecutionClientResponse
import it.evadid.distribution.formats.ExecutionClientResponse.{AdditionalLoggingOutput, ExecutionClientResponseTimestamps}
import it.evadid.distribution.command.SerializedException
import org.scalajs.dom
import scala.scalajs.js
import scala.scalajs.js.timers.setTimeout
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import java.time.Instant
import upickle.default.*

class PythonWorkerProtocolSpec extends EditorDomSuite {
  private val sent = Var(Option.empty[RunPythonRequest])
  private val failing = Var(false)
  private val value = Var[ujson.Value](ujson.Null)
  private val terminated = Var(false)

  private class FakeWorker(url: String) extends js.Object {
    private val message = Var(Option.empty[js.Function1[dom.MessageEvent, Unit]])
    private val error = Var(Option.empty[js.Function1[dom.ErrorEvent, Unit]])
    def onmessage: js.UndefOr[js.Function1[dom.MessageEvent, Unit]] = message.now().fold[js.UndefOr[js.Function1[dom.MessageEvent, Unit]]](js.undefined)(identity)
    def onmessage_=(handler: js.Function1[dom.MessageEvent, Unit]): Unit = message.set(Some(handler))
    def onerror: js.UndefOr[js.Function1[dom.ErrorEvent, Unit]] = error.now().fold[js.UndefOr[js.Function1[dom.ErrorEvent, Unit]]](js.undefined)(identity)
    def onerror_=(handler: js.Function1[dom.ErrorEvent, Unit]): Unit = error.set(Some(handler))
    def terminate(): Unit = terminated.set(true)
    def postMessage(encoded: String): Unit = {
      val request = read[Request](encoded)
      assertEquals(request.command.name, "worker.runPython")
      sent.set(Some(read[RunPythonRequest](request.command.json)))
      val now = Instant.now()
      val timestamps = ExecutionClientResponseTimestamps(now, now, now)
      val response = if failing.now() then ExecutionClientResponse.forError(timestamps, SerializedException("bad Python"),
        request.command, AdditionalLoggingOutput("before error", "traceback"))
      else ExecutionClientResponse.forValue(timestamps, RunPythonResult(value.now(), it.evadid.vm.simulation.python.ProgramLogEvent.printed(java.time.Instant.EPOCH, "output", ""),
        List(PythonCallback("turtle", "forward", List(ujson.Num(12), ujson.Str("label"))))), request.command)
      setTimeout(0) {
        message.now().get(js.Dynamic.literal(data = write(Response(request.requestId, response))).asInstanceOf[dom.MessageEvent])
      }
    }
  }

  private def workerTest[A](failure: Boolean)(run: PythonExecutionClient => scala.concurrent.Future[A]): scala.concurrent.Future[A] = {
    val global = js.Dynamic.global.globalThis
    val previous = global.selectDynamic("Worker")
    failing.set(failure); terminated.set(false); sent.set(None)
    val script = dom.document.createElement("script")
    script.setAttribute("data-eva-client", "")
    script.setAttribute("src", "https://example.test/artifacts/newest/client.js")
    dom.document.head.appendChild(script)
    global.updateDynamic("Worker")(js.constructorOf[FakeWorker])
    val client = PythonExecutionClient.worker("https://example.test/worker.js")
    run(client).andThen { case _ =>
      client.close()
      assert(terminated.now())
      global.updateDynamic("Worker")(previous)
      script.remove()
    }
  }

  test("Python consumers use typed worker commands and preserve flags, context and callback arguments") {
    workerTest(false) { client =>
      client.run(RunPythonRequest("forward(12)", callbacks = Map("turtle" -> List("forward")),
        context = Map("answer" -> ujson.Num(42)), resetGlobals = false, captureStderr = false)).map { report =>
        assertEquals(sent.now().get.callbacks, Map("turtle" -> List("forward")))
        assertEquals(sent.now().get.context, Map("answer" -> ujson.Num(42)))
        assert(!sent.now().get.resetGlobals)
        assert(!sent.now().get.captureStderr)
        assertEquals(report.stdout, "output")
        assertEquals(report.callbackOps.head.args, List(ujson.Num(12), ujson.Str("label")))
      }
    }
  }
  test("Python failures retain captured output from the worker envelope") {
    workerTest(true) { client => client.run(RunPythonRequest("raise Exception()")).failed.map { error =>
      val failure = error.asInstanceOf[PythonExecutionClient.Failure]
      assertEquals(failure.stdout, "before error")
      assertEquals(failure.stderr, "traceback")
      assertEquals(failure.message, "bad Python")
    }}
  }
  test("feedback decodes the typed result value independently of worker stdout") {
    import it.evadid.homepage.workbook.legacy.interactionPlugins.blockEnvironment.feedback.runtime.*
    workerTest(false) { _ =>
      value.set(ujson.Obj("status" -> "success", "tests" -> ujson.Arr(ujson.Obj(
        "name" -> "sum", "status" -> "passed", "hidden" -> false, "message" -> ujson.Null,
        "durationMs" -> 1, "hint" -> ujson.Null)), "stdout" -> "student output",
        "stderr" -> "", "error" -> ujson.Null, "score" -> 1))
      PythonRuntimeService.run(PythonRunRequest("print(42)", Nil, Nil, Nil, Nil, 1000)).map { result =>
        assertEquals(result.status, PythonRunStatus.Success)
        assertEquals(result.stdout, "student output")
        assertEquals(result.tests.map(_.status), Seq(PythonTestStatus.Passed))
        assertEquals(result.score, 1.0)
        assert(PythonRuntimeService.isReady)
      }.andThen { case _ =>
        PythonRuntimeService.terminateWorker()
        assert(!PythonRuntimeService.isReady)
        value.set(ujson.Null)
      }
    }
  }

}
