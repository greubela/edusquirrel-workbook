package it.evadid.distribution.clients

import it.evadid.core.util.error.{FailureCause, SerializedException}
import it.evadid.core.util.logging.{BasicLogger, Logger}
import it.evadid.distribution.command.{ExecutionCommand, ExecutionProgress}
import it.evadid.distribution.formats.ExecutionClientResponse
import it.evadid.distribution.formats.ExecutionClientResponse.ExecutionClientResponseTimestamps
import munit.FunSuite

import java.time.Instant
import scala.concurrent.{Future, Promise}
import scala.concurrent.ExecutionContext.Implicits.global

class ParallelExecutionClientSpec extends FunSuite {

  /** A worker that answers a command only when the test says so: its `n`-th command completes `starts(n)` with the
    * promise of its answer.
    */
  private final class Held extends ExecutionClient {
    val starts: Vector[Promise[(ExecutionCommand, Promise[ExecutionClientResponse])]] = Vector.fill(3)(Promise())

    override def canExecuteCommand(command: ExecutionCommand): Boolean = command.name == "job"

    override private[clients] def handleCommandExecution(logger: Logger, command: ExecutionCommand,
        progress: ExecutionProgress): Future[ExecutionClientResponse] = {
      val answer = Promise[ExecutionClientResponse]()
      starts.find(!_.isCompleted).foreach(_.success(command -> answer))
      answer.future
    }
  }

  private def job(id: Int) = ExecutionCommand("job", ujson.Obj("id" -> id))

  private def answer(start: (ExecutionCommand, Promise[ExecutionClientResponse])): Unit = {
    val now = Instant.now()
    start._2.success(ExecutionClientResponse.forValue(ExecutionClientResponseTimestamps(now, now, now), "done", start._1))
  }

  test("the first client with room takes a command; when all are busy, the next to finish takes the next waiting one") {
    val (first, second) = (Held(), Held())
    val parallel = ParallelExecutionClient(Seq(first, second))
    val answers = (1 to 3).map(id => parallel.executeResponse(BasicLogger(), job(id)))
    for {
      one <- first.starts(0).future
      two <- second.starts(0).future
      _ = assert(!first.starts(1).isCompleted && !second.starts(1).isCompleted, "the third waits while both are busy")
      _ = answer(two)
      three <- second.starts(1).future
      _ = (answer(one), answer(three))
      done <- Future.sequence(answers)
    } yield {
      assertEquals(Seq(one, two, three).map(_._1), (1 to 3).map(job))
      assertEquals(done.map(_.receivedExecutionCommand), (1 to 3).map(id => Some(job(id))))
    }
  }

  test("a command no client takes fails as unavailable instead of waiting") {
    ParallelExecutionClient(Seq(Held())).executeResponse(BasicLogger(), ExecutionCommand("other", ujson.Obj())).failed
      .map(error => assertEquals(SerializedException.statedFailureOf(error).map(_._1), Some(FailureCause.Unavailable)))
  }
}
