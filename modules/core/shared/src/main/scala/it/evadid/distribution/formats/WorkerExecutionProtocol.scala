package it.evadid.distribution.formats

import it.evadid.distribution.command.ExecutionCommand
import upickle.default.ReadWriter
import upickle.implicits.key

/** The worker transports the same response as the HTTP backend, with correlation IDs. Before its one
  * [[WorkerExecutionProtocol.Response]], a request receives [[WorkerExecutionProtocol.Started]] when the worker begins
  * it and may receive [[WorkerExecutionProtocol.Progress]] updates.
  */
object WorkerExecutionProtocol {
  case class Request(requestId: String, command: ExecutionCommand) derives ReadWriter

  /** What the worker posts about a request. */
  sealed trait Reply derives ReadWriter {
    def requestId: String
  }

  /** The request's result; it ends the request. */
  @key("response")
  case class Response(requestId: String, response: ExecutionClientResponse) extends Reply

  /** The worker began the request, after the work it waited for ([[it.evadid.distribution.command.ExecutionProgress.started]]). */
  @key("started")
  case class Started(requestId: String) extends Reply

  /** An update the running command reported ([[it.evadid.distribution.command.ExecutionProgress]]). */
  @key("progress")
  case class Progress(requestId: String, update: ujson.Value) extends Reply
}
