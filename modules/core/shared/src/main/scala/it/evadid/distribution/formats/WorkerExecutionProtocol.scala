package it.evadid.distribution.formats

import it.evadid.distribution.command.ExecutionCommand
import upickle.default.ReadWriter

/** The worker transports the same response as the HTTP backend, with correlation IDs. Before its one
  * [[WorkerExecutionProtocol.Response]], a request may receive [[WorkerExecutionProtocol.Progress]] updates.
  */
object WorkerExecutionProtocol {
  case class Request(requestId: String, command: ExecutionCommand) derives ReadWriter

  /** What the worker posts about a request. */
  sealed trait Reply derives ReadWriter {
    def requestId: String
  }
  /** The request's result; it ends the request. */
  @upickle.implicits.key("response")
  case class Response(requestId: String, response: ExecutionClientResponse) extends Reply
  /** An update the running command reported ([[it.evadid.distribution.command.ExecutionProgress]]). */
  @upickle.implicits.key("progress")
  case class Progress(requestId: String, update: ujson.Value) extends Reply
}
