package it.evadid.homepage.ultrichdemo.ai

import it.evadid.workbook.session.user.User
import it.evadid.workbook.interactions.gpt.LlmConfiguration
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.workbook.interactions.gpt.LLMCommands
import it.evadid.workbook.interactions.gpt.LLMCommands.FeedbackLlmRequest

import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.Future

final class CommandLlmClient(executor: ExecutionClient, llmConfiguration: Option[LlmConfiguration] = None, user: Option[User] = None) extends LlmClient {

  override def complete(prompt: String, systemPrompt: Option[String] = None): Future[String] =
    LLMCommands.feedbackLlmCommandFactory
      .sendCommandTo(executor, FeedbackLlmRequest(prompt, systemPrompt.getOrElse(""), llmConfiguration, user = user), None, None)
      .map(_.result)

}
