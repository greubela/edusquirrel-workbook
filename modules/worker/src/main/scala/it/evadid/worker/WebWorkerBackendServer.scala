package it.evadid.worker


import it.evadid.core.util.io.JsonText
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.distribution.command.{ExecutionCommand, ExecutionProgress}
import it.evadid.core.util.error.SerializedException
import it.evadid.distribution.formats.ExecutionClientResponse
import it.evadid.distribution.formats.ExecutionClientResponse.{AdditionalLoggingOutput, ExecutionClientResponseTimestamps}
import it.evadid.distribution.formats.WorkerExecutionProtocol.{Progress, Reply, Request, Response, Started}
import it.evadid.core.util.logging.Logger
import it.evadid.core.util.logging.derived.{ConsoleLogger, PrintToStdLogger}
import org.scalajs.dom
import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}
import scala.util.Try

/** Message-based counterpart of BackendServer, using the ExecutionClient wire format. */
object WebWorkerBackendServer {
  private given ExecutionContext = ExecutionContext.global

  def fail(received: Instant, err: Throwable, command: Option[ExecutionCommand], logger: Logger): ExecutionClientResponse = {
    logger.logError(Option(err.getMessage).getOrElse(err.getClass.getSimpleName))
    ExecutionClientResponse(ExecutionClientResponseTimestamps(received, received, Instant.now()),
      Left(SerializedException(err)), command, AdditionalLoggingOutput(logger.getOut(), logger.getErr()))
  }

  /** The encoded response to `raw`; updates the command reports while it runs are posted through `post` first. Never
    * fails: whatever goes wrong while reading, executing or encoding the request is answered as a serialized error of
    * that request, so the page learns of every failure from its reply instead of waiting for the worker's time limit.
    */
  def handleMessage(raw: String, executor: ExecutionClient = WorkerCommandHandler.executor,
      post: String => Unit = _ => ()): Future[String] = {
    val received = Instant.now()
    val logger = Logger.withNameAndPrefixes(Some(s"WorkerBackendServerLogger(Request@$received)"), PrintToStdLogger.printWarnAndError)
    val request = Try(JsonText.read[Request](raw))
    val requestId = request.map(_.requestId).orElse(Try(JsonText.parse(raw)("requestId").str)).getOrElse("unknown")

    def reply(response: ExecutionClientResponse): String = JsonText.write[Reply](Response(requestId, response))

    def failed(err: Throwable): String =
      Try(reply(fail(received, err, request.toOption.map(_.command), logger))).getOrElse(reply(fail(received, err, None, logger)))

    Try {
      val command = request.get.command
      require(requestId.nonEmpty, "Missing requestId")
      require(executor.canExecuteCommand(command), s"Unsupported worker command: ${command.name}")
      executor.executeResponse(logger, command,
        ExecutionProgress(update => post(JsonText.write[Reply](Progress(requestId, update))),
          () => post(JsonText.write[Reply](Started(requestId)))))
    }.fold(Future.failed, identity)
      .map(response => reply(response.fixReceived(received).copy(
        additionalOutput = AdditionalLoggingOutput(response.additionalOutput.loggerOut + logger.getOut(), response.additionalOutput.loggerError + logger.getErr()))))
      .recover { case err => failed(err) }
  }

  def main(args: Array[String]): Unit = {
    val scope = dom.DedicatedWorkerGlobalScope.self
    val logger = ConsoleLogger("WebWorkerBackendServer")

    def post(message: String): Unit = Try(scope.postMessage(message)).failed
      .foreach(err => logger.logError(s"Worker reply could not be posted: $err"))

    scope.onmessage = (event: dom.MessageEvent) => {
      val raw = event.data match {
        case text: String => text
        case _ => "null"
      }
      handleMessage(raw, post = post).foreach(post)
    }
  }
}
