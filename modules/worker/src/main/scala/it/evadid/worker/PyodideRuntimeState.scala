package it.evadid.worker

import it.evadid.facades.PyodideRuntime
import it.evadid.vm.execution.{ProgramLogEntry, ProgramLogEvent, ProgramLogKind}
import it.evadid.vm.execution.python.PythonModuleStubs
import java.time.{Duration, Instant}
import scala.concurrent.{ExecutionContext, Future}
import scala.util.Success

/** The worker's interpreter, once loaded, and its job chain; every transition returns a new value. Jobs load the
  * interpreter themselves, one at a time, so loading needs no state of its own: a failed load leaves `runtime` empty
  * and the next job loads again.
  */
private[worker] final case class PyodideRuntimeState(runtime: Option[PyodideRuntime], queue: Future[Unit]) {

  /** Runs `job` after every earlier job has settled, whatever its outcome. */
  def enqueue[A](job: () => Future[A])(using ExecutionContext): (PyodideRuntimeState, Future[A]) = {
    val result = queue.flatMap(_ => job())
    (copy(queue = result.transform(_ => Success(()))), result)
  }
}

private[worker] object PyodideRuntimeState {
  val initial: PyodideRuntimeState = PyodideRuntimeState(None, Future.successful(()))

  /** The console log recorded by one Python job, in arrival order. Traced calls, the program's own and those of module
    * stubs, stop entering the log after [[JobOutput.maxCalls]], marked by one final call entry, so an endless loop cannot exhaust the page.
    * `reported` entries of the log were already sent as progress, `sentInWindow` of these reports in the
    * [[JobOutput.reportWindow]] starting at `window`.
    */
  final case class JobOutput(log: Vector[ProgramLogEvent], calls: Int, reported: Int, window: Instant, sentInWindow: Int) {
    def withStdout(at: Instant, text: String): JobOutput = withText(at, ProgramLogKind.Output, text)

    def withStderr(at: Instant, text: String): JobOutput = withText(at, ProgramLogKind.Error, text)

    def withCall(at: Instant, receiver: String, call: String): JobOutput =
      withCalled(at, ProgramLogEvent(at, ProgramLogEntry.Call(ProgramLogEntry.callMessage(receiver, call))))

    /** A call of a module's recording stub, reported as its JSON ([[PythonModuleStubs.Recorded]]). */
    def withModule(at: Instant, json: String): JobOutput = withCalled(at, ProgramLogEvent(at, PythonModuleStubs.entry(json)))

    private def withCalled(at: Instant, event: => ProgramLogEvent): JobOutput =
      if calls < JobOutput.maxCalls then copy(log = log :+ event, calls = calls + 1)
      else if calls == JobOutput.maxCalls then
        copy(log = log :+ ProgramLogEvent(at, ProgramLogKind.Call, JobOutput.callsOmitted), calls = calls + 1)
      else this

    /** A step of a stepped run; the program bounds their number itself (at most `RunPythonRequest.steps`). */
    def withStep(at: Instant, state: String): JobOutput = copy(log = log :+ ProgramLogEvent(at, ProgramLogKind.Step, state))

    /** The entries not reported yet, if any are due at `now`: always when `force`d, else while the current window
      * has sent fewer than [[JobOutput.reportsPerWindow]] reports. A few lines are sent at once, so lines printed
      * before a long silent computation appear; a printing loop sends batches, not a message per line.
      */
    def dueReport(now: Instant, force: Boolean): Option[Vector[ProgramLogEvent]] =
      Option.when(log.size > reported && (force || newWindow(now) || sentInWindow < JobOutput.reportsPerWindow))(log.drop(reported))

    def markReported(now: Instant): JobOutput =
      if newWindow(now) then copy(reported = log.size, window = now, sentInWindow = 1)
      else copy(reported = log.size, sentInWindow = sentInWindow + 1)

    private def newWindow(now: Instant): Boolean = !now.isBefore(window.plus(JobOutput.reportWindow))

    private def withText(at: Instant, kind: ProgramLogKind, text: String): JobOutput =
      if text.isEmpty then this else copy(log = log :+ ProgramLogEvent(at, kind, text))
  }

  object JobOutput {
    val empty: JobOutput = JobOutput(Vector.empty, 0, 0, Instant.EPOCH, 0)
    val reportWindow: Duration = Duration.ofMillis(50)
    val reportsPerWindow = 20
    val maxCalls = 10000
    val callsOmitted = s"… further calls are not shown (limit: $maxCalls)"
  }
}
