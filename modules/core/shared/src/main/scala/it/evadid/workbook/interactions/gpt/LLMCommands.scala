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

  /** One completion of a message history: the `systemPrompt`, then the `history` as the LLM reads it (each message by
    * its author's role, [[SenderRole.llmName]]), with the session's `llmConfiguration` or the server's. `user` is the
    * requesting account as the client knows it, also a local one; it is logged, never used for access. The one way to
    * ask an LLM: hints, chats and LLM gradings alike.
    */
  case class MessageHistoryCompletionRequest(systemPrompt: String, history: MessengerModel,
      llmConfiguration: Option[LlmConfiguration] = None, user: Option[User] = None)

  object MessageHistoryCompletionRequest {
    private val fields: ReadWriter[MessageHistoryCompletionRequest] = macroRW

    /** The request of one prompt after `systemPrompt`, written by the learner's role. */
    def of(prompt: String, systemPrompt: String, llmConfiguration: Option[LlmConfiguration] = None,
        user: Option[User] = None): MessageHistoryCompletionRequest =
      MessageHistoryCompletionRequest(systemPrompt, MessengerModel(List(Message(prompt, MessengerModel.pFallbackStudent))), llmConfiguration, user)

    /** Reading requires the system prompt as a JSON string and a history with at least one message. A malformed request
      * fails with a fixed message and no cause, since decoder errors would quote the learner's messages into logs and
      * responses.
      */
    given ReadWriter[MessageHistoryCompletionRequest] = readwriter[ujson.Value].bimap[MessageHistoryCompletionRequest](writeJs(_)(using fields), json =>
      Option.when(json.objOpt.exists(fields => fields.get("systemPrompt").exists(_.strOpt.nonEmpty)))(json)
        .flatMap(valid => Try(JsonText.read[MessageHistoryCompletionRequest](valid)(using fields)).toOption)
        .filter(_.history.messages.nonEmpty)
        .getOrElse(throw IllegalArgumentException("Invalid completion request.")))
  }

  /** Text logs keep only the lengths of the system prompt and of the messages, since diagnostic output can reach the
    * client.
    */
  private def lengthsForLog(payload: ujson.Value): ujson.Value = {
    def counted(value: ujson.Value): Option[ujson.Value] = value match {
      case ujson.Num(number) if number >= 0 && number <= Int.MaxValue && number % 1 == 0 => Some(value)
      case _ => None
    }

    val fields = payload.objOpt
    val redacted = fields.exists(_.get("redacted").contains(ujson.Bool(true)))
    val system = fields.flatMap(_.get("systemPrompt")).flatMap(_.strOpt).map(text => ujson.Num(text.length))
      .orElse(fields.filter(_ => redacted).flatMap(_.get("systemPromptLength")).flatMap(counted))
    val messages = fields.flatMap(_.get("history")).flatMap(_.objOpt).flatMap(_.get("messages")).flatMap(_.arrOpt)
      .map(values => ujson.Num(values.flatMap(_.objOpt).flatMap(_.get("text")).flatMap(_.strOpt).map(_.length).sum))
      .orElse(fields.filter(_ => redacted).flatMap(_.get("historyLength")).flatMap(counted))
    ujson.Obj("redacted" -> true, "historyLength" -> messages.getOrElse(ujson.Null), "systemPromptLength" -> system.getOrElse(ujson.Null))
  }

  /** The `feedbackLlmLog` row stores the decoded request, including the account it names, without its API key; the row's
    * `userid` stays the verified account or Anonymous. A malformed request stores only the lengths.
    */
  private def requestForCommandLog(payload: ujson.Value): ujson.Value =
    Try(JsonText.read[MessageHistoryCompletionRequest](payload)).toOption
      .fold(lengthsForLog(payload))(request =>
        writeJs(request.copy(llmConfiguration = request.llmConfiguration.map(_.copy(apiKey = None)))))

  /** Under the name its log rows carry since before histories, so that old and new rows read alike. */
  lazy val messageHistoryCompletionCommand: ExecutionCommandFactory[MessageHistoryCompletionRequest, String] =
    ExecutionCommandFactory[MessageHistoryCompletionRequest, String](
      "feedback-llm-request",
      privacyFilter = Some(lengthsForLog),
      storeLogIntoTable = Some(CommandLog.FeedbackLlmAudit),
      commandLogFilter = Some(requestForCommandLog)
    )

  /** Sends `request` with `executor` and answers the LLM's text. */
  def complete(request: MessageHistoryCompletionRequest, executor: ExecutionClient)(using ExecutionContext): Future[String] =
    messageHistoryCompletionCommand.sendCommandTo(executor, request, Some(BasicLogger())).map(_.result)

}
