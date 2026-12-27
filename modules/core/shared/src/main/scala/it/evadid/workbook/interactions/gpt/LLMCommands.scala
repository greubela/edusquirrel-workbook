package it.evadid.workbook.interactions.gpt

import it.evadid.core.util.io.JsonText
import it.evadid.workbook.interactions.gpt.chat.*
import it.evadid.workbook.session.user.User
import it.evadid.distribution.command.ExecutionCommandFactory
import upickle.default.*
import it.evadid.workbook.interactions.gpt.LlmConfiguration
import it.evadid.distribution.command.CommandLog
import it.evadid.core.util.logging.BasicLogger
import it.evadid.distribution.clients.ExecutionClient

import scala.concurrent.{ExecutionContext, Future}
import scala.util.Try

object LLMCommands {

  case class MessengerChatCompletionRequest(systemPrompt: String, messengerModel: MessengerModel,
      llmConfiguration: Option[LlmConfiguration] = None) derives ReadWriter

  lazy val completeLLMCommandFactory: ExecutionCommandFactory[MessengerChatCompletionRequest, Message] = ExecutionCommandFactory[MessengerChatCompletionRequest, Message](
    "complete-llm-request", privacyFilter = Some(_ => ujson.Obj("redacted" -> true))
  )

  /** `user` is the requesting account as the client knows it, also a local one; it is logged, never used for access. */
  case class FeedbackLlmRequest(prompt: String, systemPrompt: String,
      llmConfiguration: Option[LlmConfiguration] = None, user: Option[User] = None)

  object FeedbackLlmRequest {
    private val fields: ReadWriter[FeedbackLlmRequest] = macroRW

    /** Reading requires both prompts as JSON strings; upickle alone would also accept null, numbers and booleans.
      * A malformed request fails with a fixed message and no cause, since decoder errors would quote the learner's
      * prompt into logs and responses.
      */
    given ReadWriter[FeedbackLlmRequest] = readwriter[ujson.Value].bimap[FeedbackLlmRequest](writeJs(_)(using fields), json =>
      Option.when(json.objOpt.exists(fields => List("prompt", "systemPrompt").forall(field => fields.get(field).exists(_.strOpt.nonEmpty))))(json)
        .flatMap(valid => Try(JsonText.read[FeedbackLlmRequest](valid)(using fields)).toOption)
        .getOrElse(throw IllegalArgumentException("Invalid feedback request.")))
  }

  /** Text logs keep only the prompt lengths, since diagnostic output can reach the client. */
  private def feedbackLengthsForLog(payload: ujson.Value): ujson.Value = {
    def length(field: String): ujson.Value = payload.objOpt.flatMap { fields =>
      fields.get(field).flatMap(_.strOpt).filter(_ != null).map(value => ujson.Num(value.length)).orElse {
        Option.when(fields.get("redacted").contains(ujson.Bool(true)))(fields.get(field + "Length")).flatten.filter {
          case ujson.Num(value) => value >= 0 && value <= Int.MaxValue && value % 1 == 0
          case _ => false
        }
      }
    }.getOrElse(ujson.Null)

    ujson.Obj("redacted" -> true, "promptLength" -> length("prompt"), "systemPromptLength" -> length("systemPrompt"))
  }

  /** The `feedbackLlmLog` row stores the decoded request, including the account it names, without its API key; the row's
    * `userid` stays the verified account or Anonymous. A malformed request stores only the prompt lengths.
    */
  private def feedbackRequestForCommandLog(payload: ujson.Value): ujson.Value =
    Try(JsonText.read[FeedbackLlmRequest](payload)).toOption
      .fold(feedbackLengthsForLog(payload))(request =>
        writeJs(request.copy(llmConfiguration = request.llmConfiguration.map(_.copy(apiKey = None)))))

  lazy val feedbackLlmCommandFactory: ExecutionCommandFactory[FeedbackLlmRequest, String] =
    ExecutionCommandFactory[FeedbackLlmRequest, String](
      "feedback-llm-request",
      privacyFilter = Some(feedbackLengthsForLog),
      storeLogIntoTable = Some(CommandLog.FeedbackLlmAudit),
      commandLogFilter = Some(feedbackRequestForCommandLog)
    )

  /** Sends `request` with `executor` and answers the LLM's text: the one way to ask for feedback from an LLM. */
  def requestFeedback(request: FeedbackLlmRequest, executor: ExecutionClient)(using ExecutionContext): Future[String] =
    feedbackLlmCommandFactory.sendCommandTo(executor, request, Some(BasicLogger())).map(_.result)

}
