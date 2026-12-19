import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.worker.WebWorkerBackendServer
import it.evadid.distribution.command.{ExecutionCommand, ExecutionCommandFactory}
import it.evadid.vm.worker.WorkerCommands.*
import it.evadid.workbook.interactions.qr.QrCommands.*
import it.evadid.workbook.registry.Commands
import it.evadid.distribution.formats.WorkerExecutionProtocol.{Request, Response}
import it.evadid.core.datastructures.state.State
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.vectorShapes.renderer.FlowchartGutter
import munit.FunSuite
import upickle.default.*
import scala.concurrent.{ExecutionContext, Future}
import it.evadid.distribution.formats.WorkerExecutionProtocol
import it.evadid.vm.state.snap.SnapScalaModel

class BackendWorkerTest extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private def send(id: String, name: String, data: ujson.Value) =
    WebWorkerBackendServer.handleMessage(write(Request(id, ExecutionCommand(name, data)))).map(read[Response](_))

  /** The decoded value of a successful reply. */
  private def success[T: ReadWriter](reply: Response): T = reply.response.result.toOption.get.getAs[T]

  private def chartLines(reply: Response): List[Int] = success[FlowchartGutter.Chart](reply).nodes.map(_.line)

  test("health uses the framework response and preserves correlation and timestamps") {
    send("health", health.name, writeJs(HealthRequest())).map { reply =>
      assertEquals(reply.requestId, "health")
      assertEquals(success[HealthResult](reply).commands.toSet, Commands.worker.map(_.name).toSet)
      assert(!reply.response.timestamps.timestampFinished.isBefore(reply.response.timestamps.timestampReceived))
    }
  }
  test("Snap XML parsing preserves nested elements, Unicode and attributes") {
    val xml = "<project><block s=\"外\"><block s=\"inner\"/></block></project>"
    send("xml", parseSnapXml.name, writeJs(ParseSnapXmlRequest(xml, "block"))).map { reply =>
      val result = success[List[SnapScalaModel.Element]](reply)
      assertEquals(result.map(_.attribute("s").getOrElse("")), List("外", "inner"))
    }
  }
  test("QR worker computes a full symbol with the same result as the shared model") {
    send("qr", calculateQrCode.name, writeJs(CalculateQrCodeRequest("Grüße\nQR", version = Some(2), mask = Some(3)))).map { reply =>
      val result = success[CalculateQrCodeResult](reply)
      assertEquals(result.code.text, "Grüße\nQR")
      assertEquals(result.code.config.version, 2)
      assertEquals(result.modules, result.code.modules)
    }
  }
  test("Python flowchart requests and results preserve source and the shared chart") {
    val source = "# Grüße 外\r\nx = 1\r\nif x > 0:\r\n\tprint(x)\r\nprint(2)\r\n"
    val request = FlowchartRequest(Python, source)
    assertEquals(read[FlowchartRequest](write(request)), request)
    assertEquals(readBinary[FlowchartRequest](writeBinary(request)), request)
    val expected = FlowchartGutter.of(AppLanguage.Python, source)
    assertEquals(expected.nodes.map(_.line), List(2, 3, 4, 5))
    send("flowchart", flowchart.name, writeJs(request)).map { reply =>
      assertEquals(reply.requestId, "flowchart")
      val result = success[FlowchartGutter.Chart](reply)
      assertEquals(result, expected)
      assertEquals(read[FlowchartGutter.Chart](write(result)), result)
      assertEquals(readBinary[FlowchartGutter.Chart](writeBinary(result)), result)
    }
  }
  test("unsupported Python clears the chart and the next request can succeed") {
    send("incomplete-flowchart", flowchart.name, writeJs(FlowchartRequest(Python, "break"))).flatMap { reply =>
      assertEquals(success[FlowchartGutter.Chart](reply), FlowchartGutter.empty)
      send("valid-flowchart", flowchart.name, writeJs(FlowchartRequest(Python, "print(1)")))
    }.map { reply =>
      assertEquals(chartLines(reply), List(1))
    }
  }
  test("invalid flowchart requests return an error without preventing later requests") {
    send("bad-flowchart", flowchart.name, ujson.Obj("source" -> ujson.Arr())).flatMap { reply =>
      assertEquals(reply.requestId, "bad-flowchart")
      assert(reply.response.result.isLeft)
      send("recovered-flowchart", flowchart.name, writeJs(FlowchartRequest(Python, "print(2)")))
    }.map { reply =>
      assertEquals(chartLines(reply), List(1))
    }
  }
  test("unsupported commands and invalid inputs produce serialized errors rather than hanging") {
    send("unsupported", "server-only", ujson.Obj()).flatMap { reply =>
      assert(reply.response.result.isLeft)
      send("bad-qr", calculateQrCode.name, writeJs(CalculateQrCodeRequest("x", version = Some(0))))
    }.map(reply => assert(reply.response.result.isLeft))
  }
  test("every failure of a command is answered as a serialized error of its request") {
    val command = ExecutionCommandFactory[String, String]("test.failing")
    val executor = command.toReportingLocalExecutionClient((input, _, _) =>
      if input == "throws" then throw IllegalStateException("thrown") else Future.failed(IllegalStateException("failed")))

    def failure(id: String, input: String) =
      WebWorkerBackendServer.handleMessage(write(Request(id, ExecutionCommand(command.name, ujson.Str(input)))), executor)
        .map(read[Response](_))

    failure("t", "throws").zip(failure("f", "fails")).map { (thrown, failed) =>
      assertEquals((thrown.requestId, failed.requestId), ("t", "f"))
      assertEquals(thrown.response.result.left.map(_.getMessage.contains("thrown")), Left(true))
      assertEquals(failed.response.result.left.map(_.getMessage.contains("failed")), Left(true))
    }
  }
  test("malformed commands retain a recoverable request ID and return an error") {
    WebWorkerBackendServer.handleMessage("{\"requestId\":\"broken\",\"command\":12}").map { raw =>
      val reply = read[Response](raw)
      assertEquals(reply.requestId, "broken")
      assert(reply.response.result.isLeft)
    }
  }


  test("updates a command reports are posted as progress of its request before the response") {
    val command = ExecutionCommandFactory[String, String]("test.progress")
    val executor = command.toReportingLocalExecutionClient((input, _, progress) => {
      progress.send(s"$input started")
      Future.successful(s"$input done")
    })
    val posted = State(Vector.empty[String])
    WebWorkerBackendServer.handleMessage(write(Request("p", ExecutionCommand(command.name, ujson.Str("job")))), executor,
      message => posted.update(_ :+ message)).map { raw =>
      assertEquals(posted.now().map(read[WorkerExecutionProtocol.Reply](_)),
        Vector(WorkerExecutionProtocol.Progress("p", ujson.Str("job started"))))
      assertEquals(success[String](read[Response](raw)), "job done")
    }
  }
}
