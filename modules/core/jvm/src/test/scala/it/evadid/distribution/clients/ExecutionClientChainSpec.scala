package it.evadid.distribution.clients

import it.evadid.workbook.registry.Commands.given
import it.evadid.distribution.command.{ExecutionCommand, ExecutionInfo, ExecutionProgress, ExecutionTimedOut}
import it.evadid.distribution.formats.ExecutionClientResponse
import it.evadid.core.util.error.{FailureCause, SerializedException}
import it.evadid.workbook.interactions.gpt.LLMCommands
import it.evadid.vm.worker.WorkerCommands
import it.evadid.core.util.logging.{BasicLogger, Logger}
import munit.FunSuite

import scala.concurrent.Future
import scala.concurrent.duration.DurationInt
import scala.concurrent.ExecutionContext.Implicits.global

class ExecutionClientChainSpec extends FunSuite {
  private type Result = Map[String, String]

  /** A client for the commands `accepts` admits that answers with `run`'s result, or with its error. */
  private def client(accepts: ExecutionCommand => Boolean)(run: => Future[Result]): ExecutionClient =
    new LocalExecutionClient[ujson.Value, Result] {
      override def canExecuteCommand(executionCommand: ExecutionCommand): Boolean = accepts(executionCommand)

      override protected def rawExecution(logger: Logger, input: ujson.Value, progress: ExecutionProgress): Future[Result] = run
    }

  /** A client for `commandName` that gives no answer, as a worker that cannot be loaded. */
  private def silentClient(commandName: String, failure: Throwable = Exception("worker could not be loaded")): ExecutionClient =
    new ExecutionClient {
      override def canExecuteCommand(command: ExecutionCommand): Boolean = command.name == commandName

      override private[clients] def handleCommandExecution(logger: Logger, command: ExecutionCommand,
          progress: ExecutionProgress): Future[ExecutionClientResponse] = Future.failed(failure)
    }

  private def handle(clients: List[ExecutionClient], commandName: String): Future[ExecutionInfo[Result]] =
    ExecutionClientChain(clients).handleCommand[Result](BasicLogger(), ExecutionCommand(commandName, ujson.Obj()))

  test("a command no client takes is unavailable, one whose clients gave no answer keeps the last reason as its cause") {
    handle(List(silentClient("sync")), "missing").failed.zip(
      handle(List(silentClient("sync", Exception("first")), silentClient("sync", Exception("last", Exception("underlying")))), "sync").failed
    ).map { (missing, silent) =>
      assertEquals(SerializedException.statedFailureOf(missing).map(_._1), Some(FailureCause.Unavailable))
      val serialized = silent.asInstanceOf[SerializedException]
      assert(serialized.msg.contains("2 clients tried"), serialized.msg)
      assertEquals(serialized.cause.map(_.msg), Some("last"))
      assertEquals(serialized.cause.flatMap(_.cause).map(_.msg), Some("underlying"))
    }
  }

  test("the next client takes over only when one gives no answer; an answer with an error is the result") {
    val fallback = client(_.name == "sync")(Future.successful(Map("status" -> "fallback")))
    val failing = client(_.name == "sync")(Future.failed(Exception("database connection failed")))
    val throwing = client(_.name == "sync")(throw IllegalStateException("synchronous failure"))
    handle(List(silentClient("sync"), fallback), "sync").zip(handle(List(failing, fallback), "sync")).zip(handle(List(throwing, fallback), "sync"))
      .map { case ((afterSilence, afterError), afterThrow) =>
        assertEquals(afterSilence.resultOp, Some(Map("status" -> "fallback")))
        assert(afterError.resultOp.isEmpty && afterError.toString.contains("database connection failed"), afterError.toString)
        assert(afterThrow.resultOp.isEmpty && afterThrow.toString.contains("synchronous failure"), afterThrow.toString)
      }
  }

  test("a request that ran out of time is not started over by the next client") {
    val fallback = client(_.name == "sync")(Future.successful(Map("status" -> "fallback")))
    handle(List(silentClient("sync", ExecutionTimedOut("sync", 1.second)), fallback), "sync").failed
      .map(error => assert(error.isInstanceOf[ExecutionTimedOut], error.toString))
  }

  test("a worker command that gets no answer is not sent on to the backend, which takes every other command") {
    val backend = JvmRemoteExecutionClient("127.0.0.1", 1)
    val worker = silentClient(WorkerCommands.runPython.name, Exception("worker failed"))
    assert(!backend.canExecuteCommand(ExecutionCommand(WorkerCommands.runPython.name, ujson.Obj())))
    assert(backend.canExecuteCommand(ExecutionCommand(LLMCommands.messageHistoryCompletionCommand.name, ujson.Obj())))
    handle(List(worker, backend), WorkerCommands.runPython.name).failed.map { error =>
      assert(error.getMessage.contains("1 clients tried"), error.getMessage)
      assert(error.getMessage.contains("worker failed"), error.getMessage)
    }
  }
}
