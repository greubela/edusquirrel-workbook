package it.evadid.worker


import it.evadid.distribution.clients.ExecutionClient
import it.evadid.distribution.command.{ExecutionCommand, ExecutionProgress, SerializedException}
import it.evadid.distribution.formats.ExecutionClientResponse
import it.evadid.distribution.formats.ExecutionClientResponse.{AdditionalLoggingOutput, ExecutionClientResponseTimestamps}
import it.evadid.distribution.formats.WorkerExecutionProtocol.{Progress, Reply, Request, Response}
import it.evadid.util.logging.Logger
import it.evadid.util.logging.derived.PrintToStdLogger
import org.scalajs.dom
import upickle.default.*
import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success, Try}

/** Message-based counterpart of BackendServer, using the ExecutionClient wire format. */
object WebWorkerBackendServer {
  private given ExecutionContext = ExecutionContext.global

  def fail(received: Instant, err: Throwable, command: Option[ExecutionCommand], logger: Logger): ExecutionClientResponse = {
    logger.logError(Option(err.getMessage).getOrElse(err.getClass.getSimpleName))
    ExecutionClientResponse(ExecutionClientResponseTimestamps(received, received, Instant.now()),
      Left(SerializedException(err)), command, AdditionalLoggingOutput(logger.getOut(), logger.getErr()))
  }

  /** The encoded response to `raw`; updates the command reports while it runs are posted through `post` first. */
  def handleMessage(raw: String, executor: ExecutionClient = WorkerCommandHandler.executor,
      post: String => Unit = _ => ()): Future[String] = {
    val received = Instant.now()
    val logger = Logger.withNameAndPrefixes(Some(s"WorkerBackendServerLogger(Request@$received)"), PrintToStdLogger.printWarnAndError)
    Try(read[Request](raw)) match {
      case Failure(err) =>
        val requestId = Try(ujson.read(raw)("requestId").str).getOrElse("unknown")
        Future.successful(write[Reply](Response(requestId, fail(received, err, None, logger))))
      case Success(request) =>
        val handled = Try {
          require(request.requestId.nonEmpty, "Missing requestId")
          require(executor.canExecuteCommand(request.command), s"Unsupported worker command: ${request.command.name}")
          executor.executeResponse(logger, request.command,
            ExecutionProgress(update => post(write[Reply](Progress(request.requestId, update)))))
        }.fold(Future.failed, identity)
        handled.map(response => response.fixReceived(received).copy(
          additionalOutput = AdditionalLoggingOutput(response.additionalOutput.loggerOut + logger.getOut(), response.additionalOutput.loggerError + logger.getErr())))
          .recover { case err => fail(received, err, Some(request.command), logger) }
          .map(response => write[Reply](Response(request.requestId, response)))
    }
  }

  def main(args: Array[String]): Unit = {
    val scope = dom.DedicatedWorkerGlobalScope.self
    scope.onmessage = (event: dom.MessageEvent) => {
      val raw = event.data match {
        case text: String => text
        case _ => "null"
      }
      handleMessage(raw, post = value => scope.postMessage(value)).foreach(value => scope.postMessage(value))
    }
  }
}
