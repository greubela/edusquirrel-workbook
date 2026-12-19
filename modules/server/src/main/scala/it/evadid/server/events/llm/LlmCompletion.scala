package it.evadid.server.events.llm

import it.evadid.workbook.interactions.gpt.chat.{Message, MessengerModel}
import it.evadid.workbook.interactions.gpt.LLMCommands.{FeedbackLlmRequest, MessengerChatCompletionRequest}
import it.evadid.workbook.interactions.gpt.LlmConfiguration
import it.evadid.server.{BlockingExecution, SafeFailure, ServerConfig}
import it.evadid.core.util.logging.derived.ConsoleLogger
import play.api.libs.json.{JsArray, Json}
import java.net.URI
import java.net.http.{HttpClient, HttpRequest, HttpResponse, HttpTimeoutException}
import java.io.IOException
import javax.net.ssl.SSLException
import java.time.Duration
import scala.annotation.tailrec
import scala.concurrent.Future
import scala.util.{Failure, Success, Try}

/** OpenAI-compatible chat completions with the request's own configuration or the server's `defaults`, whose models
  * are tried in order until one answers.
  */
final class LlmCompletion(defaults: ServerConfig.Llm) {

  import LlmCompletion.*

  def handleLlmChatRequest(request: MessengerChatCompletionRequest): Future[Message] = {
    val messages = JsArray(request.messengerModel.orderedMessages.map(message =>
      Json.obj("role" -> message.author.role.llmName, "content" -> message.text)))
    complete(request.systemPrompt, messages, request.llmConfiguration)
      .map(completion => Message(completion.text, MessengerModel.pAgent))(using BlockingExecution.context)
  }

  /** The feedback text and the token counts the provider reported for it. */
  def handleFeedbackLlmRequest(request: FeedbackLlmRequest): Future[Completion] =
    complete(request.systemPrompt, Json.arr(Json.obj("role" -> "user", "content" -> request.prompt)),
      request.llmConfiguration)

  private def complete(system: String, messages: JsArray, provided: Option[LlmConfiguration]): Future[Completion] =
    BlockingExecution(firstCompletion(resolve(provided, defaults))(send(system, messages, _)))

  private def send(system: String, messages: JsArray, configuration: LlmConfiguration): Completion = {
    val body = Json.obj("model" -> configuration.model, "messages" ->
      (Json.arr(Json.obj("role" -> "system", "content" -> system)) ++ messages)) ++
      configuration.maxTokens.map(value => Json.obj(tokenLimitField(configuration) -> value)).getOrElse(Json.obj())
    val builder = HttpRequest.newBuilder(URI.create(configuration.endpoint)).timeout(Duration.ofSeconds(60))
      .header("Content-Type", "application/json")
    configuration.apiKey.foreach(key => builder.header("Authorization", "Bearer " + key))
    val response = withRequestContext {
      client.send(builder.POST(HttpRequest.BodyPublishers.ofString(body.toString)).build(), HttpResponse.BodyHandlers.ofString())
    }
    decodeResponse(response.statusCode(), response.body())
  }
}

object LlmCompletion {
  /** Token counts from the response's OpenAI-compatible `usage`; absent when the provider reports none. */
  final case class TokenUsage(input: Option[Long], output: Option[Long])

  final case class Completion(text: String, usage: TokenUsage)

  private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30))
    .followRedirects(HttpClient.Redirect.NEVER).build()

  private val logger = ConsoleLogger("LlmCompletion")

  /** The configurations to try in order: a supplied configuration alone, complete as it is (its fields are never
    * filled from server credentials), otherwise one per server model.
    */
  private[server] def resolve(provided: Option[LlmConfiguration], defaults: => ServerConfig.Llm): Seq[LlmConfiguration] =
    provided.fold(defaults.configurations)(Seq(_)).map(validated)

  /** The completion of the first configuration whose request succeeds. A failure moves on to the next one, unless
    * it interrupted the thread; the last failure is thrown as it is when there was one configuration, otherwise
    * summarised with each model's reason (reasons hold no credentials or request data, see [[withRequestContext]]).
    */
  private[server] def firstCompletion(configurations: Seq[LlmConfiguration])(send: LlmConfiguration => Completion): Completion = {
    @tailrec
    def attempt(remaining: List[LlmConfiguration], failures: Vector[(String, Throwable)]): Completion = remaining match {
      case Nil => failures match {
        case Vector((_, only)) => throw only
        case _ => throw IllegalStateException("Every configured LLM model failed: " +
          failures.map((model, error) => s"$model: ${error.getMessage}").mkString("; "))
      }
      case configuration :: rest => Try(send(configuration)) match {
        case Success(completion) => completion
        case Failure(error) if Thread.currentThread().isInterrupted => throw error
        case Failure(error) =>
          rest.headOption.foreach(next => logger.logWarn(s"LLM model ${configuration.model} failed (${error.getMessage}); trying ${next.model}."))
          attempt(rest, failures :+ (configuration.model -> error))
      }
    }

    attempt(configurations.toList, Vector.empty)
  }

  /** OpenAI's API takes `max_completion_tokens` for every chat model and rejects `max_tokens` for its reasoning
    * models; other OpenAI-compatible providers may know only `max_tokens`.
    */
  private[server] def tokenLimitField(configuration: LlmConfiguration): String =
    if Try(URI.create(configuration.endpoint).getHost).toOption.contains(URI.create(LlmConfiguration.defaultEndpoint).getHost)
    then "max_completion_tokens" else "max_tokens"

  private def validated(configuration: LlmConfiguration): LlmConfiguration = {
    val target = Try(URI.create(configuration.endpoint)).toOption.filter(uri =>
        Set("https", "http")(Option(uri.getScheme).getOrElse("")) && uri.getHost != null && uri.getUserInfo == null && uri.getFragment == null)
      .getOrElse(throw IllegalArgumentException("LLM endpoint must be an absolute HTTP(S) URL without embedded credentials"))
    require(configuration.apiKey.forall(key => key.nonEmpty && !key.exists(_.isControl)), "Invalid LLM API key")
    require(configuration.model.trim.nonEmpty, "LLM model must not be empty")
    require(configuration.maxTokens.forall(_ > 0), "LLM token limit must be positive")
    if target.toString == LlmConfiguration.defaultEndpoint then require(configuration.apiKey.nonEmpty, "LLM API key is not configured")
    configuration
  }

  /** Avoid retaining provider/network exceptions: they can echo keys, prompts or URL query parameters. */
  private[server] def withRequestContext[A](send: => A): A = SafeFailure.guard {
    case _: HttpTimeoutException => "LLM request timed out; check provider availability or try a shorter request."
    case _: SSLException => "LLM TLS connection failed; check the provider certificate and server trust configuration."
    case _: IOException => "Could not reach the LLM provider; check the endpoint, DNS and server network access."
    case _: InterruptedException =>
      Thread.currentThread().interrupt()
      "LLM request was interrupted before completion; retry after the server is available."
  }(send)

  private[server] def decodeResponse(status: Int, body: String): Completion = {
    // Provider responses can echo authorization headers or payloads; never retain their body in errors.
    if status / 100 != 2 then {
      val reason = status match {
        case 401 | 403 => "The provider rejected access; check the API key and model permissions."
        case 404 => "The provider could not find the endpoint or model; check the configured API URL and model."
        case 429 => "The provider rate limit or quota was exceeded; retry later or check available credits."
        case code if code >= 500 => "The provider is unavailable or failed internally; retry later."
        case _ => "The provider rejected the request; check model and request configuration."
      }
      throw IllegalStateException(s"LLM request failed (HTTP $status): $reason")
    }
    val json = Try(Json.parse(body)).getOrElse(throw IllegalStateException("Could not decode LLM response: provider returned invalid JSON; check the API endpoint and proxy."))
    val text = (json \ "choices").asOpt[JsArray].flatMap(_.value.headOption)
      .flatMap(choice => (choice \ "message" \ "content").asOpt[String])
      .getOrElse(throw IllegalStateException("Could not decode LLM response: missing choices[0].message.content; an OpenAI-compatible chat completion response is required."))

    def count(field: String): Option[Long] = (json \ "usage" \ field).asOpt[Long].filter(_ >= 0)

    Completion(text, TokenUsage(count("prompt_tokens"), count("completion_tokens")))
  }
}
