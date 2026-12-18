package it.evadid.workbook.interactions.gpt

import it.evadid.core.datastructures.chat.{Message, MessengerModel, SenderRole}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.distribution.commandTypes.LLMCommands
import it.evadid.distribution.commandTypes.LLMCommands.MessengerChatCompletionRequest
import it.evadid.workbook.abstractions.ExecutionContextInformation

import scala.concurrent.{ExecutionContext, Future}

/** The hint chat of a [[GptInteractionElement]]: the assistant answers each message of the learner, following the
  * universal system prompt `prompts/scaffoldingSystemPrompt`. A failed reply adds nothing to the chat; the caller
  * reports it, and the learner can ask again.
  */
object ScaffoldingChat {
  val systemPromptId: LanguageMapContentId = LanguageMapContentId("prompts/scaffoldingSystemPrompt")

  /** Whether the assistant should answer `chat`: its last message is the learner's. */
  def awaitsReply(chat: MessengerModel): Boolean = chat.orderedMessages.lastOption.exists(_.author.role == SenderRole.USER)

  /** The assistant's reply to `chat`, asked of the LLM through the context's executor; fails if the context has no
    * language maps, the system prompt cannot be resolved or the LLM gives no answer.
    */
  def reply(chat: MessengerModel, context: ExecutionContextInformation): Future[Message] = {
    given ExecutionContext = context.futureExecutionContext

    context.languageMapIdResolver match {
      case None => Future.failed(IllegalStateException("No language maps to resolve the system prompt"))
      case Some(resolver) => TextInputLlmSupport.resolve(Seq(systemPromptId), resolver).flatMap { (_, content) =>
        val request = MessengerChatCompletionRequest(content(systemPromptId), chat, context.llmConfiguration)
        LLMCommands.completeLLMCommandFactory.sendCommandTo(context.executor, request).map(_.result)
      }
    }
  }
}
