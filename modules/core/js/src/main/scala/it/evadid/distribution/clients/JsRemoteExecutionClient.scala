package it.evadid.distribution.clients

import it.evadid.distribution.command.CommandRegistry


import it.evadid.core.util.io.JsonText
import it.evadid.distribution.command.*
import it.evadid.distribution.formats.ExecutionClientResponse
import it.evadid.core.util.logging.Logger
import org.scalajs.dom
import org.scalajs.dom.{RequestCredentials, Response}

import java.time.Instant
import scala.concurrent.Future
import scala.scalajs.js
import scala.util.control.NonFatal
import scala.util.Try
import it.evadid.core.util.error.{FailureCause, SerializedException}

private case class JsRemoteExecutionClient(hostname: String, port: Int, authorization: Option[Authorization])(using
    protected val registry: CommandRegistry) extends RemoteExecutionClient {

  def sendCommand(logger: Logger, executionCommand: ExecutionCommand, pDest: String, pBody: String): Future[Response] = {
    logger.logInfo("JsRemoteExecutionClient: sent request and waiting for a response")
    val keepalive = JsRemoteExecutionClient.outlivesPage(pBody)
    val encoded: Future[(dom.BodyInit, Boolean)] = Future.unit.flatMap { _ =>
      // A request that must outlive the page starts at once, without waiting for the compression stream.
      if (!keepalive && pBody.length >= 1024 && js.typeOf(js.Dynamic.global.CompressionStream) != "undefined") {
        val source = new dom.Blob(js.Array(pBody)).asInstanceOf[js.Dynamic].stream()
        val compressed = source.pipeThrough(js.Dynamic.newInstance(js.Dynamic.global.CompressionStream)("gzip"))
        new dom.Response(compressed.asInstanceOf[dom.BodyInit]).arrayBuffer().toFuture
          .map(bytes => (bytes.asInstanceOf[dom.BodyInit], true))
      } else Future.successful((pBody, false))
    }

    encoded.recoverWith { case NonFatal(_) =>
      Future.failed(SerializedException(s"Could not encode backend request for command ${executionCommand.name}; browser request compression failed."))
    }.flatMap { (payload, gzip) =>
      val requestHeaders = List(
        "Content-Type" -> "application/json",
        Authorization.headerName -> authorization.map(_.value).getOrElse("")
      ) ++ Option.when(gzip)("Content-Encoding" -> "gzip")
      val init = new dom.RequestInit {
        method = dom.HttpMethod.POST
        headers = js.Dictionary(requestHeaders *).asInstanceOf[dom.HeadersInit]
        body = payload
        credentials = RequestCredentials.include
        signal = js.Dynamic.global.AbortSignal.timeout(JsRemoteExecutionClient.requestTimeoutMillis).asInstanceOf[dom.AbortSignal]
      }
      // scalajs-dom's RequestInit has no `keepalive` field.
      init.asInstanceOf[js.Dynamic].updateDynamic("keepalive")(keepalive)
      Future.unit.flatMap { _ => dom.fetch(pDest, init).toFuture }.recoverWith { case NonFatal(error) =>
        val name = error match {
          case jsError: js.JavaScriptException =>
            Try(jsError.exception.asInstanceOf[js.Dynamic].selectDynamic("name").asInstanceOf[String]).getOrElse("")
          case _ => ""
        }
        val (cause, reason) = name match {
          case "TimeoutError" => (FailureCause.TimedOut, "The backend did not respond within 60 seconds; it may be stalled or unavailable.")
          case "AbortError" => (FailureCause.Unreachable, "The browser canceled the request before it completed.")
          case _ => (FailureCause.Unreachable, "The backend could not be reached; check network access, the backend URL and browser CORS errors.")
        }
        // Fetch errors can contain URLs or request details; do not echo them.
        Future.failed(SerializedException.failed(cause, s"Backend request for command ${executionCommand.name} failed: $reason"))
      }
    }
  }


  def handleResponse(logger: Logger, response: Response): Future[ExecutionClientResponse] = {
    logger.logInfo(s"JsRemoteExecutionClient: received a response (code ${response.status})!")
    response.text().toFuture.recoverWith { case NonFatal(_) =>
      Future.failed(SerializedException.failed(FailureCause.Unreachable,
        s"Could not read backend response body (HTTP ${response.status}); the connection closed or the response was interrupted."))
    }.flatMap { text =>
      if (!response.ok) {
        val error = Try(handleText(logger, text)).toOption.flatMap(_.result.left.toOption)
        val detail = error.map(_.msg).getOrElse(Try(JsonText.parse(text)("error").str).getOrElse(response.statusText))
        // A server error or an unavailable server may answer later; other statuses reject the request itself.
        val cause = if response.status >= 500 then FailureCause.Unreachable else FailureCause.Internal
        Future.failed(SerializedException.failed(cause, s"Server responded with status ${response.status}: $detail"))
      } else Future.fromTry(Try(handleText(logger, text)))
    }
  }

  def handleText(logger: Logger, text: String): ExecutionClientResponse =
    try JsonText.read(text)(using ExecutionClientResponse.derived$ReadWriter)
    catch case NonFatal(_) =>
      // Successful login responses can contain credentials; never echo the body or raw parser error.
      throw SerializedException.failed(FailureCause.Unreadable, "Could not decode backend execution response: expected the current JSON response format. Check that client and server use the same version and that the proxy returns the backend response.")

  /** The backend refuses login-only commands without a valid token: fail them here, before serializing or sending. */
  override protected def sendTo(logger: Logger, ip: String, port: Int, executionCommand: ExecutionCommand): Future[ExecutionClientResponse] =
    if !executionCommand.requiresLogin then send(logger, executionCommand)
    else authorization match {
      case Some(granted) if granted.expiresAt.isAfter(Instant.now()) => send(logger, executionCommand)
      case Some(granted) => Future.failed(SerializedException.failed(FailureCause.Unavailable,
        s"Command ${executionCommand.name} requires a signed-in account, but the session expired at ${granted.expiresAt}; it was not sent."))
      case None => Future.failed(SerializedException.failed(FailureCause.Unavailable,
        s"Command ${executionCommand.name} requires a signed-in account; it was not sent."))
    }

  private def send(logger: Logger, executionCommand: ExecutionCommand): Future[ExecutionClientResponse] = {
    val body = JsonText.write(executionCommand)
    val dest = if (hostname.startsWith("http")) s"$hostname:$port/executeCommand" else s"https://$hostname:$port/executeCommand"

    sendCommand(logger, executionCommand, dest, body).flatMap(response => handleResponse(logger, response))
  }

}

private object JsRemoteExecutionClient {
  /** Queued sync operations wait for each request, so an unresponsive backend must fail in bounded time. */
  val requestTimeoutMillis: Int = 60000

  /** Browsers keep at most 64 KiB of `keepalive` request bodies in flight; larger requests are sent as usual. */
  private val keepaliveBodyBytes: Double = 60 * 1024

  /** Whether a request with `body` is sent with `keepalive`, so that closing the page does not cancel it: while the
    * page is hidden or being left (when [[it.evadid.workbook.control.InteractionSync.sendPending]] sends what is
    * pending), for bodies the browser accepts. Workers have no document and never keep requests alive.
    */
  def outlivesPage(body: String): Boolean =
    js.typeOf(js.Dynamic.global.document) != "undefined" && dom.document.visibilityState == dom.VisibilityState.hidden &&
      new dom.Blob(js.Array(body)).size <= keepaliveBodyBytes
}
