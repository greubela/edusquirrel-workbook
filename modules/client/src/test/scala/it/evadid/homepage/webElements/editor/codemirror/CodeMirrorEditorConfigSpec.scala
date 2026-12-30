package it.evadid.homepage.webElements.editor.codemirror

import it.evadid.vm.conversion.FlowKind


import it.evadid.workbook.registry.Commands.given
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.analysis.FlowchartGutter
import it.evadid.distribution.clients.{SharedWorkerExecutionClient, WebWorkerExecutionClient}
import it.evadid.distribution.command.ExecutionTimedOut
import it.evadid.core.util.error.SerializedException
import it.evadid.distribution.formats.{ExecutionClientResponse, WorkerExecutionProtocol}
import it.evadid.distribution.formats.ExecutionClientResponse.ExecutionClientResponseTimestamps
import it.evadid.homepage.control.analysis.SharedWorkerCache
import it.evadid.vm.worker.WorkerCommands
import munit.FunSuite
import org.scalajs.dom
import upickle.default.*

import java.time.Instant
import scala.collection.mutable.ListBuffer
import scala.concurrent.Future
import scala.scalajs.js
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

class CodeMirrorEditorConfigSpec extends FunSuite {
  private def chart(label: String) = FlowchartGutter.Chart(
    List(FlowchartGutter.Node(1, FlowKind.Process, 0, label)), Nil, List(1))

  private class FakeWorker(timeoutMilliseconds: Double) {
    val sent = ListBuffer.empty[String]
    var terminated = false
    private val raw = js.Dynamic.literal(
      postMessage = ((message: String) => {
        sent += message;
        ()
      }): js.Function1[String, Unit],
      terminate = (() => {
        terminated = true
      }): js.Function0[Unit])
    val client = WebWorkerExecutionClient.fromWorker(raw.asInstanceOf[dom.Worker], timeoutMilliseconds)

    private def receive(response: ExecutionClientResponse, index: Int): Unit = {
      val request = read[WorkerExecutionProtocol.Request](sent(index))
      raw.selectDynamic("onmessage").asInstanceOf[js.Function1[dom.MessageEvent, Unit]](
        js.Dynamic.literal(data = write(WorkerExecutionProtocol.Response(request.requestId, response))).asInstanceOf[dom.MessageEvent])
    }

    /** The worker begins request `index`: its time limit starts. */
    def start(index: Int = 0): Unit = {
      val request = read[WorkerExecutionProtocol.Request](sent(index))
      raw.selectDynamic("onmessage").asInstanceOf[js.Function1[dom.MessageEvent, Unit]](
        js.Dynamic.literal(data = write[WorkerExecutionProtocol.Reply](WorkerExecutionProtocol.Started(request.requestId))).asInstanceOf[dom.MessageEvent])
    }

    def reply(result: FlowchartGutter.Chart, index: Int = 0): Unit = {
      val request = read[WorkerExecutionProtocol.Request](sent(index))
      val now = Instant.now()
      receive(ExecutionClientResponse.forValue(ExecutionClientResponseTimestamps(now, now, now), result, request.command), index)
    }

    def fail(index: Int = 0): Unit = {
      val request = read[WorkerExecutionProtocol.Request](sent(index))
      val now = Instant.now()
      receive(ExecutionClientResponse.forError(ExecutionClientResponseTimestamps(now, now, now),
        SerializedException("chart failed"), request.command), index)
    }
  }

  private def charts(workers: Workers, capacity: Int = 32) =
    SharedWorkerCache(WorkerCommands.flowchart, WorkerCommands.FlowchartRequest(Python, _: String),
      SharedWorkerExecutionClient(() => workers.create()), capacity)

  private class Workers(timeoutMilliseconds: Double = 1000) {
    val created = ListBuffer.empty[FakeWorker]

    def create(): WebWorkerExecutionClient = {
      val worker = new FakeWorker(timeoutMilliseconds)
      created += worker
      worker.client
    }
  }

  test("only languages with a flowchart source get a gutter") {
    import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, Java, Python, SQL, SnapLanguage}
    import it.evadid.homepage.webElements.editor.codemirror.CodeMirrorFlowchartSource
    assert(CodeMirrorFlowchartSource.forLanguage(Python).isDefined)
    assert(CodeMirrorFlowchartSource.forLanguage(Java).isDefined)
    assertEquals(CodeMirrorFlowchartSource.forLanguage(Python), CodeMirrorFlowchartSource.forLanguage(Python), "editors share one source")
    Seq(ArduinoC, SnapLanguage, SQL).foreach(language => assertEquals(CodeMirrorFlowchartSource.forLanguage(language), None, language.name))
  }

  test("identical requests share one worker request and are answered from the cache afterwards") {
    val workers = new Workers
    val cache = charts(workers)
    val first = cache.loadAsFuture("print(1)")
    val second = cache.loadAsFuture("print(1)")
    assertEquals(workers.created.size, 1)
    assertEquals(workers.created.head.sent.size, 1)
    workers.created.head.reply(chart("shared"))
    first.zip(second).map { (a, b) =>
      assertEquals(a, b)
      assertEquals(cache.loadAsFuture("print(1)").value.flatMap(_.toOption), Some(chart("shared")))
      assertEquals(workers.created.head.sent.size, 1, "a remembered result needs no request")
    }
  }

  test("all requests of the page share one worker and all complete") {
    val workers = new Workers
    val cache = charts(workers)
    val first = cache.loadAsFuture("print(1)")
    val second = cache.loadAsFuture("print(2)")
    assertEquals(workers.created.size, 1)
    assertEquals(workers.created.head.sent.size, 2)
    assert(!workers.created.head.terminated, "a newer request never cancels another consumer's request")
    workers.created.head.reply(chart("second"), 1)
    workers.created.head.reply(chart("first"), 0)
    first.zip(second).map((a, b) => assertEquals((a, b), (chart("first"), chart("second"))))
  }

  test("a failed request is forgotten and retried on the same worker") {
    val workers = new Workers
    val cache = charts(workers)
    val failed = cache.loadAsFuture("print(1)").failed
    workers.created.head.fail()
    failed.flatMap { error =>
      assert(error.getMessage.contains("chart failed"))
      val retry = cache.loadAsFuture("print(1)")
      assertEquals(workers.created.size, 1)
      assertEquals(workers.created.head.sent.size, 2)
      workers.created.head.reply(chart("retried"), 1)
      retry
    }.map(result => assertEquals(result, chart("retried")))
  }

  private def send(worker: SharedWorkerExecutionClient, source: String): Future[FlowchartGutter.Chart] =
    WorkerCommands.flowchart.sendCommandTo(worker, WorkerCommands.FlowchartRequest(Python, source)).map(_.result)

  test("a request that another's time-out interrupts is sent again, to the replacement worker") {
    val workers = new Workers(timeoutMilliseconds = 5)
    val worker = SharedWorkerExecutionClient(() => workers.create())
    val stuck = send(worker, "while True: pass")
    val waiting = send(worker, "print(1)")
    workers.created.head.start()
    stuck.failed.flatMap { error =>
      assert(error.isInstanceOf[ExecutionTimedOut], error)
      assert(workers.created.head.terminated)
      val resent = scala.concurrent.Promise[Unit]()
      js.timers.setTimeout(0)(resent.success(()))
      resent.future
    }.flatMap { _ =>
      assertEquals(workers.created.size, 2)
      workers.created.last.reply(chart("again"))
      waiting
    }.map(result => assertEquals(result, chart("again")))
  }

  test("a stopped worker is replaced by the next request") {
    val workers = new Workers
    val worker = SharedWorkerExecutionClient(() => workers.create())
    val stopped = send(worker, "print(1)").failed
    workers.created.head.client.close()
    stopped.flatMap { _ =>
      val next = send(worker, "print(2)")
      assertEquals(workers.created.size, 2)
      workers.created.last.reply(chart("fresh"))
      next
    }.map(result => assertEquals(result, chart("fresh")))
  }

  test("only the latest keys up to the capacity are remembered") {
    val workers = new Workers
    val cache = charts(workers, capacity = 1)
    val first = cache.loadAsFuture("print(1)")
    workers.created.head.reply(chart("first"))
    first.flatMap { _ =>
      cache.loadAsFuture("print(2)")
      cache.loadAsFuture("print(1)")
      assertEquals(workers.created.head.sent.size, 3, "the evicted key is requested again")
      Future.unit
    }
  }
}
