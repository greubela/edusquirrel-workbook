package it.evadid.server.events.llm

import it.evadid.workbook.registry.Commands.given
import it.evadid.server.{ServerConfig, TestServerConfig}

import it.evadid.workbook.interactions.gpt.LlmConfiguration
import it.evadid.workbook.interactions.gpt.LLMCommands.*
import munit.FunSuite
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import scala.concurrent.Await
import scala.concurrent.duration.*
import it.evadid.workbook.interactions.gpt.chat.MessengerModel
import java.util.concurrent.{LinkedBlockingQueue, TimeUnit}
import java.nio.charset.StandardCharsets
import it.evadid.distribution.command.ExecutionCommand

class LlmConfigurationSpec extends FunSuite {
  private val environment = Map("OPENAI_API_URL" -> "https://backend.example/v1/chat/completions", "OPENAI_API_KEY" -> "backend-secret", "OPENAI_MODEL" -> "backend-model")

  private def serverDefaults(settings: Map[String, String]) = TestServerConfig(settings.toSeq *).llm

  private val completion = LlmCompletion(serverDefaults(Map.empty))
  test("absent configuration uses server defaults; supplied configuration is used without merging") {
    val defaults = LlmCompletion.resolve(None, serverDefaults(environment))
    assertEquals(defaults, Seq(LlmConfiguration("https://backend.example/v1/chat/completions", "backend-model", Some("backend-secret"))))
    val custom = LlmConfiguration(defaults.head.endpoint, "own-model", None)
    assertEquals(LlmCompletion.resolve(Some(custom), throw AssertionError("Server defaults must not be read")), Seq(custom))
    assert(!defaults.toString.contains("backend-secret"))
    intercept[IllegalArgumentException](LlmCompletion.resolve(Some(custom.copy(endpoint = "https://user:password@example.com")), serverDefaults(environment)))
    intercept[IllegalArgumentException](LlmCompletion.resolve(Some(custom.copy(maxTokens = Some(0))), serverDefaults(environment)))
  }
  test("feedback and chat HTTP requests use supplied configuration without logging credentials") {
    val server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0)
    val captured = new LinkedBlockingQueue[(String, String)]()
    server.createContext("/chat", exchange => {
      captured.add((exchange.getRequestHeaders.getFirst("Authorization"), new String(exchange.getRequestBody.readAllBytes(), StandardCharsets.UTF_8)))
      val body = """{"choices":[{"message":{"content":"fixture response"}}],"usage":{"prompt_tokens":17,"completion_tokens":5}}""".getBytes(StandardCharsets.UTF_8)
      exchange.sendResponseHeaders(200, body.length)
      exchange.getResponseBody.write(body)
      exchange.close()
    })
    server.start()
    try {
      val config = LlmConfiguration(s"http://127.0.0.1:${server.getAddress.getPort}/chat", "own-model", Some("session-secret"), Some(123))
      val request = FeedbackLlmRequest("question", "instructions", Some(config))
      assertEquals(Await.result(completion.handleFeedbackLlmRequest(request), 10.seconds),
        LlmCompletion.Completion("fixture response", LlmCompletion.TokenUsage(Some(17), Some(5))))
      val (authorization, body) = captured.poll(1, TimeUnit.SECONDS)
      assertEquals(authorization, "Bearer session-secret")
      val json = ujson.read(body)
      assertEquals(json("model").str, "own-model")
      assertEquals(json("max_tokens").num, 123d)
      val logged = ExecutionCommand(feedbackLlmCommandFactory.name, upickle.default.writeJs(request)).stripPrivacySensitiveInformation().json.toString
      assert(!logged.contains("session-secret"))
      assert(!logged.contains("question"))
      val audited = ExecutionCommand(feedbackLlmCommandFactory.name, upickle.default.writeJs(request)).forCommandLog().json.toString
      assert(audited.contains("question"))
      assert(!audited.contains("session-secret"))
      assertEquals(LlmCompletion.tokenLimitField(config.copy(endpoint = LlmConfiguration.defaultEndpoint)), "max_completion_tokens")
      val chat = MessengerChatCompletionRequest("instructions", MessengerModel(Nil), Some(config))
      assertEquals(Await.result(completion.handleLlmChatRequest(chat), 10.seconds).text, "fixture response")
      assert(!ExecutionCommand(completeLLMCommandFactory.name, upickle.default.writeJs(chat)).stripPrivacySensitiveInformation().json.toString.contains("session-secret"))
    } finally server.stop(0)
  }

  test("the server's models are tried in their listed order until one answers") {
    val listed = LlmCompletion.resolve(None, serverDefaults(environment.updated("OPENAI_MODEL", " first, ,second ")))
    assertEquals(listed.map(_.model), Seq("first", "second"))
    assertEquals(ServerConfig.listSetting(Some("""["first", second]""")), Seq("first", "second"))
    assertEquals(ServerConfig.listSetting(Some("first")), Seq("first"))
    assert(listed.forall(_.apiKey.contains("backend-secret")))
    assertEquals(LlmCompletion.resolve(None, serverDefaults(environment - "OPENAI_MODEL")).map(_.model), LlmConfiguration.defaultModels)

    def answer(model: String) = LlmCompletion.Completion(model, LlmCompletion.TokenUsage(None, None))

    def failing(model: String) = IllegalStateException(s"LLM request failed (HTTP 404): no $model")

    assertEquals(LlmCompletion.firstCompletion(listed)(c => answer(c.model)).text, "first")
    assertEquals(LlmCompletion.firstCompletion(listed)(c => if c.model == "first" then throw failing("first") else answer(c.model)).text, "second")

    val allFailed = intercept[IllegalStateException](LlmCompletion.firstCompletion(listed)(c => throw failing(c.model)))
    assert(allFailed.getMessage.contains("first: LLM request failed (HTTP 404): no first"), allFailed.getMessage)
    assert(allFailed.getMessage.contains("second: LLM request failed (HTTP 404): no second"), allFailed.getMessage)
    val only = failing("own-model")
    assertEquals(intercept[IllegalStateException](LlmCompletion.firstCompletion(listed.take(1))(_ => throw only)), only)
  }
}
