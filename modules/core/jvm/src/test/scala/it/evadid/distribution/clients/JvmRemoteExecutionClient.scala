package it.evadid.distribution.clients

import it.evadid.core.util.io.JsonText
import it.evadid.distribution.command.*
import it.evadid.distribution.formats.ExecutionClientResponse
import it.evadid.core.util.logging.Logger

import java.net.URI
import java.net.http.*
import scala.concurrent.Future
import scala.util.control.NonFatal

case class JvmRemoteExecutionClient(hostname: String, port: Int) extends RemoteExecutionClient {

  override protected given registry: CommandRegistry = it.evadid.workbook.registry.Commands.registry

  private val httpClient = HttpClient.newHttpClient()

  override protected def sendTo(logger: Logger, hostname: String, port: Int, executionCommand: ExecutionCommand): Future[ExecutionClientResponse] = Future {
    val commandJson = executionCommand.toJson
    val request = HttpRequest
      .newBuilder(URI.create(s"http://$hostname:$port/executeCommand"))
      .header("Content-Type", "application/json")
      .POST(HttpRequest.BodyPublishers.ofString(commandJson))
      .build()

    logger.logInfo("JvmRemoteExecutionClient: finished building request")

    val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
    if (response.statusCode() != 200) {
      val msg = s"Server responded with status ${response.statusCode()}: ${response.body()}"
      logger.logError(msg)
      throw new RuntimeException(msg)
    }
    try {
      JsonText.read[ExecutionClientResponse](response.body())
    } catch case NonFatal(e) =>
      logger.logException(e)
      throw e
  }
}




