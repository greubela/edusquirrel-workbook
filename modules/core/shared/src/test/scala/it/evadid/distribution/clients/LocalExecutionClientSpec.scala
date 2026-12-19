package it.evadid.distribution.clients

import it.evadid.workbook.registry.Commands.given
import it.evadid.distribution.command.{ExecutionCommand, ExecutionProgress}
import it.evadid.core.util.error.SerializedException
import it.evadid.core.util.logging.{BasicLogger, Logger}
import scala.concurrent.{Future, Promise}
import scala.concurrent.ExecutionContext.Implicits.global
import munit.FunSuite
import it.evadid.distribution.formats.ExecutionClientResponse

class LocalExecutionClientSpec extends FunSuite {
  private def client(run: Int => Future[Int]): ExecutionClient = new LocalExecutionClient[Int, Int] {
    override def canExecuteCommand(command: ExecutionCommand): Boolean = command.name == "calculate"

    override protected def rawExecution(logger: Logger, input: Int, progress: ExecutionProgress): Future[Int] = run(input)
  }

  private val command = ExecutionCommand("calculate", ujson.Num(3))

  test("decoding failures return a failed Future without invoking the handler") {
    val called = Promise[Unit]()
    client { _ => called.success(()); Future.successful(1) }
      .executeResponse(BasicLogger(), command.copy(json = ujson.Str("not an integer"))).failed.map { error =>
        assert(error.getMessage.contains("Unsupported request format"))
        assert(!called.isCompleted)
      }
  }

  test("request decoding redacts private values from previews and nested parser causes") {
    val secret = "private-login-token"
    val request = ExecutionCommand("login-command", ujson.Obj(
      "userMail" -> "test@example.invalid", "accessToken" -> secret))
    client(_ => Future.successful(1)).executeResponse(BasicLogger(), request).failed.map { error =>
      val serialized = error.asInstanceOf[SerializedException]
      assert(serialized.msg.contains("login-command"))
      assert(serialized.cause.nonEmpty)
      assert(!serialized.toJson.contains(secret))
    }
  }

  test("synchronous and asynchronous failures use the same response envelope and preserve causes") {
    val error = SerializedException("calculation failed", IllegalStateException("root cause"))
    val clients = List(client(_ => throw error), client(_ => Future.failed(error)))
    Future.traverse(clients)(_.executeResponse(BasicLogger(), command)).map { responses =>
      responses.foreach { response =>
        assert(response.result.left.toOption.get eq error)
        assertEquals(response.result.left.toOption.get.cause.map(_.msg), Some("root cause"))
      }
    }
  }

  test("completion waits for the handler and decodes its successful result") {
    val entered = Promise[Int]()
    val completed = Promise[Int]()
    val response = client { value => entered.success(value); completed.future }.executeResponse(BasicLogger(), command)
    entered.future.flatMap { value =>
      assertEquals(value, 3)
      assert(!response.isCompleted)
      completed.success(9)
      response.map(result => assertEquals(result.successOrThrow[Int](BasicLogger(), command, result.timestamps.timestampReceived).result, 9))
    }
  }

  test("a missing response fails the request instead of reading through null") {
    val silent = new ExecutionClient {
      override def canExecuteCommand(executionCommand: ExecutionCommand): Boolean = true

      override private[clients] def handleCommandExecution(logger: Logger, executionCommand: ExecutionCommand,
          progress: ExecutionProgress): Future[ExecutionClientResponse] =
        Future.successful(null)
    }
    silent.handleCommand[Int](BasicLogger(), command).failed.map(error => assert(error.getMessage.contains("calculate"), error.getMessage))
  }
}
