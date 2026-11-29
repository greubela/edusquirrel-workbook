package it.evadid.worker

import it.evadid.distribution.commandTypes.WorkerCommands.PythonCallback
import it.evadid.facades.PyodideRuntime
import it.evadid.vm.simulation.python.{ProgramLogEvent, ProgramLogKind}
import java.time.Instant
import it.evadid.worker.PyodideRuntimeState.*
import scala.concurrent.{ExecutionContext, Future}
import scala.scalajs.js
import scala.util.{Failure, Success, Try}

/** The worker's Pyodide lifecycle and its job chain; every transition returns a new value. */
private[worker] final case class PyodideRuntimeState(interpreter: Interpreter, queue: Future[Unit]) {

  /** Runs `job` after every earlier job has settled, whatever its outcome. */
  def enqueue[A](job: () => Future[A])(using ExecutionContext): (PyodideRuntimeState, Future[A]) = {
    val result = queue.flatMap(_ => job())
    (copy(queue = result.transform(_ => Success(()))), result)
  }

  def startLoading(runtime: Future[PyodideRuntime]): PyodideRuntimeState = interpreter match {
    case Interpreter.NotStarted => copy(interpreter = Interpreter.Loading(runtime))
    case other => illegal("start loading", other)
  }

  /** A failed load returns to `NotStarted` so the next job retries. */
  def finishLoading(result: Try[PyodideRuntime]): PyodideRuntimeState = (interpreter, result) match {
    case (Interpreter.Loading(_), Success(runtime)) => copy(interpreter = Interpreter.Ready(runtime, Session.empty))
    case (Interpreter.Loading(_), Failure(_)) => copy(interpreter = Interpreter.NotStarted)
    case (other, _) => illegal("finish loading", other)
  }

  def withNamespace(namespace: js.Dynamic): PyodideRuntimeState = updateSession(_.copy(namespace = Some(namespace)))
  def withoutModules: PyodideRuntimeState = updateSession(_.copy(modules = Set.empty))
  def withModule(module: String): PyodideRuntimeState = updateSession(session => session.copy(modules = session.modules + module))

  def session: Session = interpreter match {
    case Interpreter.Ready(_, session) => session
    case other => illegal("read the session", other)
  }

  private def updateSession(change: Session => Session): PyodideRuntimeState = interpreter match {
    case Interpreter.Ready(runtime, session) => copy(interpreter = Interpreter.Ready(runtime, change(session)))
    case other => illegal("change the session", other)
  }

  private def illegal(action: String, state: Interpreter): Nothing =
    throw IllegalStateException(s"Cannot $action while the Python interpreter is $state")
}

private[worker] object PyodideRuntimeState {
  val initial: PyodideRuntimeState = PyodideRuntimeState(Interpreter.NotStarted, Future.successful(()))

  enum Interpreter {
    case NotStarted
    case Loading(runtime: Future[PyodideRuntime])
    case Ready(runtime: PyodideRuntime, session: Session)
  }

  /** Python globals and the callback modules registered for the latest job. */
  final case class Session(namespace: Option[js.Dynamic], modules: Set[String])
  object Session {
    val empty: Session = Session(None, Set.empty)
  }

  /** The console log and callbacks recorded by one Python job, in arrival order. Traced calls stop entering the log
    * after [[JobOutput.maxCalls]], marked by one final call entry, so an endless loop cannot exhaust the page.
    * `reported` entries of the log were already sent as progress, `sentInWindow` of these reports in the
    * [[JobOutput.reportWindow]] starting at `window`.
    */
  final case class JobOutput(log: Vector[ProgramLogEvent], calls: Int, callbacks: Vector[PythonCallback],
      reported: Int, window: Instant, sentInWindow: Int) {
    def withStdout(at: Instant, text: String): JobOutput = withText(at, ProgramLogKind.Output, text)
    def withStderr(at: Instant, text: String): JobOutput = withText(at, ProgramLogKind.Error, text)
    def withCall(at: Instant, receiver: String, call: String): JobOutput =
      if calls < JobOutput.maxCalls then
        copy(log = log :+ ProgramLogEvent(at, ProgramLogKind.Call, ProgramLogEvent.callMessage(receiver, call)), calls = calls + 1)
      else if calls == JobOutput.maxCalls then
        copy(log = log :+ ProgramLogEvent(at, ProgramLogKind.Call, JobOutput.callsOmitted), calls = calls + 1)
      else this
    def withCallback(callback: PythonCallback): JobOutput = copy(callbacks = callbacks :+ callback)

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
    val empty: JobOutput = JobOutput(Vector.empty, 0, Vector.empty, 0, Instant.EPOCH, 0)
    val reportWindow: java.time.Duration = java.time.Duration.ofMillis(50)
    val reportsPerWindow = 20
    val maxCalls = 10000
    val callsOmitted = s"… further calls are not shown (limit: $maxCalls)"
  }
}
