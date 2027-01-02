package it.evadid.distribution.clients

import it.evadid.core.util.io.JsonText
import it.evadid.distribution.command.{ExecutionCommand, ExecutionInterrupted, ExecutionProgress, ExecutionTimedOut}
import it.evadid.core.util.error.{FailureCause, SerializedException}
import it.evadid.distribution.command.CommandRegistry
import it.evadid.facades.Workers
import it.evadid.distribution.formats.ExecutionClientResponse
import it.evadid.distribution.formats.WorkerExecutionProtocol.{Progress, Reply, Request, Response, Started}
import it.evadid.core.util.logging.Logger
import org.scalajs.dom
import it.evadid.core.datastructures.state.State
import scala.concurrent.{Future, Promise}
import scala.scalajs.js
import scala.scalajs.js.timers.{SetTimeoutHandle, clearTimeout, setTimeout}
import scala.util.{Failure, Success, Try}
import scala.concurrent.duration.FiniteDuration

/** A reusable ExecutionClient backed by a dedicated browser worker. The client creates its transport and hands it
  * its handlers at that moment, so no message can arrive before the client is ready to receive it. The worker answers
  * every request, a failure as a serialized error of that request (`WebWorkerBackendServer`); the time limit only ends
  * a worker that no longer answers at all, such as one running a program that never yields. A request's time counts
  * from when the worker reports it started ([[WorkerExecutionProtocol.Started]]), so a request waiting behind others
  * or for the worker's interpreter to load spends none; `limit` gives each command its time. The request that runs
  * past the limit fails with [[ExecutionTimedOut]]; the others still pending fail with [[ExecutionInterrupted]], as the
  * worker is terminated.
  */
final class WebWorkerExecutionClient private[clients](connect: WebWorkerExecutionClient.Connect,
    supportedCommands: Set[String], limit: ExecutionCommand => FiniteDuration) extends ExecutionClient {

  private case class Pending(command: ExecutionCommand, promise: Promise[ExecutionClientResponse],
      timer: Option[SetTimeoutHandle], progress: ExecutionProgress)

  /** Request numbering, in-flight requests and the reason the client stopped, changed only as one value. */
  private case class Requests(nextId: Long = 0, pending: Map[String, Pending] = Map.empty, stopped: Option[Throwable] = None)

  private val requests = State(Requests())
  private val transport = connect(receive, stop(_))

  /** Whether the client still sends requests: it was neither closed nor stopped. */
  def running: Boolean = requests.now().stopped.isEmpty

  override def canExecuteCommand(command: ExecutionCommand): Boolean =
    requests.now().stopped.isEmpty && supportedCommands.contains(command.name)

  override private[clients] def handleCommandExecution(logger: Logger, command: ExecutionCommand,
      progress: ExecutionProgress): Future[ExecutionClientResponse] =
    requests.now().stopped match {
      case Some(cause) => Future.failed(cause)
      case None if !canExecuteCommand(command) => Future.failed(SerializedException.failed(FailureCause.Unavailable, s"Unsupported worker command: ${command.name}"))
      case None =>
        val id = (requests.now().nextId + 1).toString
        val promise = Promise[ExecutionClientResponse]()
        requests.update(current => current.copy(nextId = current.nextId + 1, pending = current.pending + (id -> Pending(command, promise, None, progress))))
        Try(transport.postMessage(JsonText.write(Request(id, command)))).failed.foreach(stop(_))
        promise.future
    }

  /** A reply that names a pending request ends only that request, whether it answers it or cannot be accepted; data
    * that names no request means the worker no longer follows the protocol, which stops the client.
    */
  private def receive(data: Any): Unit = {
    val text = data match {
      case text: String => Success(text)
      case _ => Failure(SerializedException.failed(FailureCause.Unreadable, "Worker response must be a JSON string"))
    }
    text.flatMap(raw => Try(JsonText.read[Reply](raw))) match {
      // Updates of a request still pending go to its progress; a failing receiver does not end the request.
      case Success(Progress(requestId, update)) => requests.now().pending.get(requestId).foreach(request => Try(request.progress.report(update)))
      case Success(Started(requestId)) => started(requestId)
      case Success(reply: Response) =>
        requests.now().pending.get(reply.requestId).foreach { request =>
          finish(reply.requestId,
            if reply.response.receivedExecutionCommand.exists(_ != request.command) ||
              (reply.response.result.isRight && !reply.response.receivedExecutionCommand.contains(request.command)) then
              Failure(SerializedException.failed(FailureCause.Unreadable, "Worker response does not match the requested command"))
            else Success(reply.response))
        }
      case Failure(err) =>
        val malformed = SerializedException.failed(FailureCause.Unreadable, "Malformed worker response", Some(err))
        text.flatMap(raw => Try(JsonText.parse(raw)("requestId").str)).toOption.filter(requests.now().pending.contains) match {
          case Some(requestId) => finish(requestId, Failure(malformed))
          case None => stop(malformed)
        }
    }
  }

  /** The worker began `requestId`: its time limit starts. A worker that runs past it is terminated, which also stops a
    * program that never ends.
    */
  private def started(requestId: String): Unit =
    requests.now().pending.get(requestId).filter(_.timer.isEmpty).foreach { request =>
      val timer = setTimeout(limit(request.command).toMillis.toDouble)(timedOut(requestId))
      requests.update(current => current.copy(pending = current.pending.updated(requestId, request.copy(timer = Some(timer)))))
      Try(request.progress.started())
    }

  private def timedOut(requestId: String): Unit =
    requests.now().pending.get(requestId).foreach { request =>
      finish(requestId, Failure(ExecutionTimedOut(request.command.name, limit(request.command))))
      stop(SerializedException("Worker stopped after a request ran out of time"), interrupted = true)
    }

  private def finish(requestId: String, outcome: Try[ExecutionClientResponse]): Unit =
    requests.now().pending.get(requestId).foreach { request =>
      requests.update(current => current.copy(pending = current.pending - requestId))
      request.timer.foreach(clearTimeout)
      request.promise.tryComplete(outcome)
    }

  /** Stops the client for `cause`; its pending requests fail with it, or as [[ExecutionInterrupted]] when they are
    * `interrupted` by another request's time-out.
    */
  private def stop(cause: Throwable, interrupted: Boolean = false): Unit = {
    val before = requests.now()
    if before.stopped.isEmpty then {
      requests.set(before.copy(pending = Map.empty, stopped = Some(cause)))
      before.pending.values.foreach { request =>
        request.timer.foreach(clearTimeout)
        request.promise.tryFailure(if interrupted then ExecutionInterrupted(request.command.name) else cause)
      }
      // The transport is absent only if connecting itself reported a failure.
      Option(transport).foreach(created => Try(created.terminate()))
    }
  }

  /** Also fails in-flight requests. A closed client is never silently replaced or executed on the GUI thread. */
  def close(): Unit = stop(SerializedException("Worker execution client closed"))
}

object WebWorkerExecutionClient {
  trait Transport {
    def postMessage(message: String): Unit

    def terminate(): Unit
  }

  /** Creates a transport that delivers worker messages and failures to the given handlers. */
  type Connect = (Any => Unit, Throwable => Unit) => Transport

  /** A new worker of `scriptPath` whose every request has `limit`, such as the worker of one run ([[fromWorker]]). */
  def apply(scriptPath: String, limit: FiniteDuration)(using CommandRegistry): WebWorkerExecutionClient =
    fromWorker(Workers.module(scriptPath).createLoadedInstance(), ownLimit = Some(limit))

  /** A worker that takes the `commands` named, by default all of the registry's worker jobs. Each request has its
    * command's time limit ([[CommandRegistry.timeLimit]]), or `ownLimit`, as a worker of one run has the run's.
    */
  def fromWorker(worker: dom.Worker, commands: Option[Set[String]] = None, ownLimit: Option[FiniteDuration] = None)
    (using registry: CommandRegistry): WebWorkerExecutionClient =
    new WebWorkerExecutionClient(DomWorkerTransport(worker, _, _), commands.getOrElse(registry.worker.map(_.name).toSet),
      command => ownLimit.getOrElse(registry.timeLimit(command.name)))

  private class DomWorkerTransport(worker: dom.Worker, onMessage: Any => Unit, onFailure: Throwable => Unit) extends Transport {
    worker.onmessage = (event: dom.MessageEvent) => onMessage(event.data)
    // A script that cannot be loaded is reported by a plain event without a message.
    worker.onerror = (event: dom.ErrorEvent) => {
      val reason = if js.isUndefined(event.asInstanceOf[js.Dynamic].message) then "The worker could not be loaded"
      else s"Worker error: ${event.message} at ${event.filename}:${event.lineno}"
      onFailure(SerializedException.failed(FailureCause.Unreachable, reason))
    }
    worker.asInstanceOf[js.Dynamic].onmessageerror = ((_: dom.MessageEvent) => onFailure(SerializedException.failed(FailureCause.Unreadable, "Worker message could not be decoded"))): js.Function1[dom.MessageEvent, Unit]

    override def postMessage(message: String): Unit = worker.postMessage(message)

    override def terminate(): Unit = worker.terminate()
  }
}
