package it.evadid.homepage.ultrichdemo.runtime


import com.raquo.airstream.state.Var
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.distribution.commandTypes.WorkerCommands.*
import it.evadid.distribution.formats.WorkerExecutionProtocol.{Request, Response}
import it.evadid.distribution.formats.ExecutionClientResponse
import it.evadid.distribution.formats.ExecutionClientResponse.{AdditionalLoggingOutput, ExecutionClientResponseTimestamps}
import it.evadid.distribution.command.SerializedException
import org.scalajs.dom
import scala.scalajs.js
import scala.scalajs.js.timers.setTimeout
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import java.time.{Instant}
import upickle.default.*
import it.evadid.vm.simulation.python.ProgramLogEvent
import scala.concurrent.Future

/** The demo runs its tests through the workbook's `runPython` command on a worker of its own. */
class PythonRuntimeServiceSpec extends EditorDomSuite {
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
      else ExecutionClientResponse.forValue(timestamps, RunPythonResult(value.now(), ProgramLogEvent.printed(Instant.EPOCH, "output", "")), request.command)
      setTimeout(0) {
        message.now().get(js.Dynamic.literal(data = write(Response(request.requestId, response))).asInstanceOf[dom.MessageEvent])
      }
    }
  }

  /** Runs `body` with the fake as the page's worker; the service's worker is terminated afterwards. */
  private def withWorker[A](failure: Boolean)(body: => Future[A]): Future[A] = {
    val global = js.Dynamic.global.globalThis
    val previous = global.selectDynamic("Worker")
    failing.set(failure);
    terminated.set(false);
    sent.set(None)
    val script = dom.document.createElement("script")
    script.setAttribute("data-eva-client", "")
    script.setAttribute("src", "https://example.test/artifacts/newest/client.js")
    dom.document.head.appendChild(script)
    global.updateDynamic("Worker")(js.constructorOf[FakeWorker])
    body.andThen { case _ =>
      PythonRuntimeService.terminateWorker()
      assert(terminated.now())
      assert(!PythonRuntimeService.isReady)
      global.updateDynamic("Worker")(previous)
      script.remove()
      value.set(ujson.Null)
    }
  }

  private val request = PythonRunRequest("import numpy\nprint(42)", Seq(PythonUnitTest("sum", "assert True", hint = Some("visible hint"))),
    Seq(PythonUnitTest("secret", "assert True", hint = Some("hidden hint"))), Seq(PythonFixture("data/a.txt", "x")), Seq("numpy"), 1000)

  test("the source, tests and fixtures travel as context, the packages load, and the typed report is decoded with the worker's output") {
    withWorker(failure = false) {
      value.set(ujson.Obj("status" -> "success", "tests" -> ujson.Arr(ujson.Obj(
        "name" -> "sum", "status" -> "passed", "hidden" -> false, "message" -> ujson.Null,
        "durationMs" -> 1, "hint" -> ujson.Null)), "error" -> ujson.Null, "score" -> 1))
      PythonRuntimeService.run(request).map { result =>
        val sentRequest = sent.now().get
        assertEquals(sentRequest.packages, Seq("numpy"))
        assertEquals(sentRequest.context("_eva_code_source"), ujson.Str(request.code))
        assertEquals(sentRequest.context("_eva_tests").arr.map(test => (test("name").str, test("hidden").bool, test("hint"))).toList,
          List(("sum", false, ujson.Str("visible hint")), ("secret", true, ujson.Null)))
        assertEquals(sentRequest.context("_eva_fixtures"), ujson.Arr(ujson.Obj("path" -> "data/a.txt", "content" -> "x", "isBinary" -> false)))
        assert(!sentRequest.code.contains(request.code), "the source is data, not part of the script")
        assertEquals(result.status, PythonRunStatus.Success)
        assertEquals(result.stdout, "output")
        assertEquals(result.tests.map(_.status), Seq(PythonTestStatus.Passed))
        assertEquals(result.score, 1.0)
        assert(PythonRuntimeService.isReady)
      }
    }
  }

  test("a failing worker request becomes a runtime error with its message") {
    withWorker(failure = true) {
      PythonRuntimeService.run(request).map { result =>
        assertEquals(result.status, PythonRunStatus.RuntimeError)
        assertEquals(result.error, Some("bad Python"))
      }
    }
  }
}
