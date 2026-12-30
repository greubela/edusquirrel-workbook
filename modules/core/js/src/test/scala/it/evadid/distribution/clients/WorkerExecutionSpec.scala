package it.evadid.distribution.clients


import it.evadid.distribution.command.{ExecutionCommand, ExecutionCommandFactory, ExecutionInfo, ExecutionInterrupted, ExecutionProgress, ExecutionTimedOut}
import it.evadid.core.util.error.SerializedException
import it.evadid.distribution.formats.{ExecutionClientResponse, WorkerExecutionProtocol}
import it.evadid.distribution.formats.ExecutionClientResponse.ExecutionClientResponseTimestamps
import it.evadid.core.util.logging.Logger
import it.evadid.core.util.logging.derived.PrintToStdLogger
import munit.FunSuite
import upickle.default.*
import java.time.Instant
import scala.concurrent.ExecutionContext.Implicits.global
import scala.collection.mutable.ListBuffer
import scala.concurrent.Future
import scala.concurrent.duration.{FiniteDuration, MILLISECONDS}

class WorkerExecutionSpec extends FunSuite {
  private val logger = Logger.withNameAndPrefixes(Some("worker-test"), PrintToStdLogger.printWarnAndError)

  private class Fake extends WebWorkerExecutionClient.Transport {
    var receive: Any => Unit = _ => ()
    var fail: Throwable => Unit = _ => ()
    var terminated = false
    val sent = ListBuffer.empty[String]

    def connect(message: Any => Unit, failure: Throwable => Unit): Fake = {
      receive = message;
      fail = failure;
      this
    }

    override def postMessage(message: String): Unit = sent += message

    override def terminate(): Unit = terminated = true

    def reply(index: Int, value: String): Unit = {
      val request = read[WorkerExecutionProtocol.Request](sent(index))
      val now = Instant.now()
      receive(write(WorkerExecutionProtocol.Response(request.requestId,
        ExecutionClientResponse.forValue(ExecutionClientResponseTimestamps(now, now, now), value, request.command))))
    }
  }

  private def client(fake: Fake, timeout: Double = 1000) = new WebWorkerExecutionClient(fake.connect, Set("test"), timeout)

  private val command = ExecutionCommand("test", ujson.Obj("text" -> "Grüße\n\"外\""))

  test("typed framework calls correlate concurrent responses even when returned in reverse order") {
    val fake = new Fake;
    val worker = client(fake)
    val first = worker.handleCommand[String](logger, command)
    val second = worker.handleCommand[String](logger, command)
    fake.reply(1, "second");
    fake.reply(0, "first");
    fake.reply(0, "duplicate")
    first.zip(second).map { (a, b) =>
      assertEquals(a.asInstanceOf[ExecutionInfo.ExecutionSuccess[String]].result, "first")
      assertEquals(b.asInstanceOf[ExecutionInfo.ExecutionSuccess[String]].result, "second")
      worker.close()
    }
  }
  test("worker crashes fail all pending and future requests") {
    val fake = new Fake;
    val worker = client(fake)
    val a = worker.executeResponse(logger, command);
    val b = worker.executeResponse(logger, command)
    fake.fail(SerializedException("crashed"))
    assert(!worker.canExecuteCommand(command));
    assert(fake.terminated)
    intercept[SerializedException](worker.executeResponse(logger, command).value.get.get)
    a.failed.zip(b.failed).map((x, y) => {
      assertEquals(x.getMessage, "crashed");
      assertEquals(y.getMessage, "crashed")
    })
  }
  test("malformed responses and explicit close do not leave unresolved promises") {
    val fake = new Fake;
    val worker = client(fake)
    val a = worker.executeResponse(logger, command)
    fake.receive("not-json")
    a.failed.map { _ => assert(fake.terminated) }
  }
  test("a request's time counts from its start: past it, the worker is terminated and the requests waiting are interrupted") {
    val fake = new Fake;
    val worker = client(fake, 5)
    val running = worker.executeResponse(logger, command);
    val waiting = worker.executeResponse(logger, command)
    val started = scala.concurrent.Promise[Unit]()
    val timed = worker.executeResponse(logger, command, ExecutionProgress(_ => (), () => started.trySuccess(())))
    // Nothing has started yet: waiting, longer than the limit, costs no time.
    val waited = scala.concurrent.Promise[Unit]()
    scala.scalajs.js.timers.setTimeout(20)(waited.success(()))
    waited.future.flatMap { _ =>
      assert(!fake.terminated)
      fake.receive(write[WorkerExecutionProtocol.Reply](WorkerExecutionProtocol.Started("3")))
      for {
        _ <- started.future
        error <- timed.failed
        first <- running.failed
        second <- waiting.failed
      } yield {
        assert(fake.terminated)
        assert(!worker.running)
        error match {
          case timedOut: ExecutionTimedOut =>
            assertEquals(timedOut.command, "test")
            assertEquals(timedOut.limit, FiniteDuration(5, MILLISECONDS))
          case other => fail(s"expected a typed timeout, got $other")
        }
        assert(first.isInstanceOf[ExecutionInterrupted] && second.isInstanceOf[ExecutionInterrupted])
      }
    }
  }
  test("unsupported commands are rejected before being posted") {
    val fake = new Fake;
    val worker = client(fake)
    val other = ExecutionCommand("http-only", ujson.Obj())
    assert(!worker.canExecuteCommand(other))
    worker.executeResponse(logger, other).failed.map { _ => assertEquals(fake.sent.size, 0); worker.close() }
  }
  test("typed factories work with the worker client") {
    val fake = new Fake;
    val worker = client(fake)
    val factory = ExecutionCommandFactory[String, String]("test")
    val reply = factory.sendCommandTo(worker, "外\nGrüße", Some(logger))
    assertEquals(read[WorkerExecutionProtocol.Request](fake.sent.head).command.json.str, "外\nGrüße")
    fake.reply(0, "factory result")
    reply.map(value => {
      assertEquals(value.result, "factory result");
      worker.close()
    })
  }
  test("closing fails in-flight requests and prevents reuse") {
    val fake = new Fake;
    val worker = client(fake)
    val reply = worker.executeResponse(logger, command)
    worker.close();
    worker.close()
    reply.failed.map { _ => assert(fake.terminated); assert(!worker.canExecuteCommand(command)) }
  }
  test("a reply that cannot be accepted fails only its own request") {
    val fake = new Fake;
    val worker = client(fake)
    val mismatched = worker.executeResponse(logger, command)
    val malformed = worker.executeResponse(logger, command)
    val other = worker.executeResponse(logger, command)
    val now = Instant.now()
    fake.receive(write(WorkerExecutionProtocol.Response("1", ExecutionClientResponse.forValue(
      ExecutionClientResponseTimestamps(now, now, now), "wrong", ExecutionCommand("other", ujson.Obj())))))
    fake.receive("{\"requestId\":\"2\",\"response\":12}")
    fake.reply(2, "other")
    for {
      mismatch <- mismatched.failed
      broken <- malformed.failed
      answered <- other
    } yield {
      assert(mismatch.getMessage.contains("does not match"))
      assert(broken.getMessage.contains("Malformed"))
      assertEquals(answered.result.map(_.getAs[String]), Right("other"))
      assert(!fake.terminated); assert(worker.canExecuteCommand(command))
      worker.close()
    }
  }
  test("a worker failure can use the next explicitly configured pool client") {
    val fake = new Fake;
    val worker = client(fake)
    val local = ExecutionCommandFactory[ujson.Value, String]("test")
      .toLocalExecutionClient((_, _) => Future.successful("fallback"))
    val reply = ExecutionClientPool(List(worker, local)).handleCommand[String](logger, command)
    fake.fail(SerializedException("worker unavailable"))
    reply.map(value => assertEquals(value.resultOp, Some("fallback")))
  }
  test("worker timeouts must be positive and finite") {
    List(0.0, -1.0, Double.PositiveInfinity, Double.NaN).foreach { timeout =>
      intercept[IllegalArgumentException](client(new Fake, timeout))
    }
  }
  test("a worker that cannot accept messages fails the request and is terminated") {
    val fake = new Fake {
      override def postMessage(message: String): Unit = throw IllegalStateException("worker is closing")
    }
    val worker = client(fake)
    worker.executeResponse(logger, command).failed.map { error =>
      assertEquals(error.getMessage, "worker is closing")
      assert(fake.terminated)
      assert(!worker.canExecuteCommand(command))
    }
  }

  test("progress updates reach their pending request's receiver until its response ends it") {
    val fake = new Fake;
    val worker = client(fake)
    val updates = ListBuffer.empty[String]
    val reply = worker.executeResponse(logger, command, ExecutionProgress.of[String](updates += _))
    val other = worker.executeResponse(logger, command)
    fake.receive(write[WorkerExecutionProtocol.Reply](WorkerExecutionProtocol.Progress("1", ujson.Str("first"))))
    fake.receive(write[WorkerExecutionProtocol.Reply](WorkerExecutionProtocol.Progress("2", ujson.Str("other request"))))
    fake.receive(write[WorkerExecutionProtocol.Reply](WorkerExecutionProtocol.Progress("1", ujson.Arr(1))))
    fake.receive(write[WorkerExecutionProtocol.Reply](WorkerExecutionProtocol.Progress("1", ujson.Str("second"))))
    fake.reply(0, "done")
    fake.receive(write[WorkerExecutionProtocol.Reply](WorkerExecutionProtocol.Progress("1", ujson.Str("late"))))
    fake.reply(1, "other")
    reply.zip(other).map { _ =>
      assertEquals(updates.toList, List("first", "second"), "undecodable and late updates are dropped")
      assert(!fake.terminated, "updates do not disturb the worker")
      worker.close()
    }
  }
}
