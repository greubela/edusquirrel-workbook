package it.evadid.workbook.interactions.gpt

import it.evadid.core.datastructures.chat.{Message, MessengerModel, SenderRole}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.language.control.LanguageMapIdResolver
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.distribution.commandTypes.LLMCommands
import it.evadid.distribution.commandTypes.LLMCommands.MessengerChatCompletionRequest
import it.evadid.llm.LlmConfiguration

import scala.concurrent.{ExecutionContext, Future}

/** The hint chat of a [[GptInteractionElement]]: the assistant answers each message of the learner, following the
  * universal system prompt `prompts/scaffoldingSystemPrompt`. A failed reply adds nothing to the chat; the caller
  * reports it, and the learner can ask again.
  */
object ScaffoldingChat {
  private given ExecutionContext = ExecutionContext.global

  val systemPromptId: LanguageMapContentId = LanguageMapContentId("prompts/scaffoldingSystemPrompt")

  /** Whether the assistant should answer `chat`: its last message is the learner's. */
  def awaitsReply(chat: MessengerModel): Boolean = chat.orderedMessages.lastOption.exists(_.author.role == SenderRole.USER)

  /** The assistant's reply to `chat`, asked of the LLM through `client`; fails if the system prompt cannot be resolved
    * or the LLM gives no answer.
    */
  def reply(chat: MessengerModel, resolver: LanguageMapIdResolver, configuration: Option[LlmConfiguration],
      client: ExecutionClient): Future[Message] = {
    val request = TextInputLlmSupport.resolve(Seq(systemPromptId), resolver)
      .map((_, content) => MessengerChatCompletionRequest(content(systemPromptId), chat, configuration))
    LLMCommands.completeLLMCommandFactory.waitAndSendCommandTo(client, request).map(_.result)
  }
}
