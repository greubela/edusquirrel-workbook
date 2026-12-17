package it.evadid.worker

import it.evadid.vm.simulation.python.{ProgramLogEvent, ProgramLogKind}
import java.time.Instant
import it.evadid.worker.PyodideRuntimeState.*
import munit.FunSuite
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.util.Success

class PyodideRuntimeStateSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  test("jobs start only after earlier jobs settle, including failed ones") {
    val gate = Promise[Unit]()
    val (afterFirst, first) = PyodideRuntimeState.initial.enqueue(() => gate.future.flatMap(_ => Future.failed[Int](RuntimeException("boom"))))
    val started = Promise[Unit]()
    val (_, second) = afterFirst.enqueue { () =>
      started.success(())
      Future.successful(2)
    }
    assert(!started.isCompleted)
    gate.success(())
    for {
      firstResult <- first.transform(Success(_))
      secondResult <- second
    } yield {
      assert(firstResult.isFailure)
      assertEquals(secondResult, 2)
    }
  }

  test("job output keeps output, errors and traced calls in one log in arrival order") {
    val at = Instant.parse("2026-11-29T10:00:00Z")
    val output = JobOutput.empty.withStdout(at, "a").withStderr(at, "e").withStdout(at, "").withCall(at, "Turtle", "forward(100)")
      .withStdout(at, "b")
    assertEquals(output.log, Vector(
      ProgramLogEvent(at, ProgramLogKind.Output, "a"), ProgramLogEvent(at, ProgramLogKind.Error, "e"),
      ProgramLogEvent(at, ProgramLogKind.Call, "Turtle -> forward(100)"), ProgramLogEvent(at, ProgramLogKind.Output, "b")))
  }

  test("traced calls stop entering the log after the limit, marked once; printed output continues") {
    val at = Instant.EPOCH
    val output = (0 to JobOutput.maxCalls + 5).foldLeft(JobOutput.empty)((current, i) => current.withCall(at, "Turtle", s"forward($i)"))
      .withStdout(at, "done\n")
    assertEquals(output.log.count(_.kind == ProgramLogKind.Call), JobOutput.maxCalls + 1)
    assertEquals(output.log.takeRight(2).map(_.message), Vector(JobOutput.callsOmitted, "done\n"))
  }

  test("progress sends a few entries at once, batches a printing loop per window, and sends the rest when forced") {
    val start = Instant.parse("2026-11-29T10:00:00Z")

    def burst(output: JobOutput, at: Instant, sends: Int): JobOutput =
      (1 to sends).foldLeft(output) { (current, i) =>
        val next = current.withStdout(at, s"$i\n")
        assertEquals(next.dueReport(at, force = false).map(_.size), Some(1), s"entry $i is sent at once")
        next.markReported(at)
      }

    val budgetUsed = burst(JobOutput.empty, start, JobOutput.reportsPerWindow)
    val held = budgetUsed.withStdout(start, "a").withCall(start, "Turtle", "left(90)")
    assertEquals(held.dueReport(start.plusMillis(10), force = false), None, "beyond the budget, entries wait for the next window")
    assertEquals(held.dueReport(start.plus(JobOutput.reportWindow), force = false).map(_.map(_.message)),
      Some(Vector("a", "Turtle -> left(90)")))
    assertEquals(held.dueReport(start.plusMillis(10), force = true).map(_.size), Some(2))
    val next = held.markReported(start.plus(JobOutput.reportWindow))
    assertEquals(next.sentInWindow, 1, "a new window starts its budget")
    assertEquals(next.dueReport(start, force = true), None, "nothing new, nothing sent")
  }
}
