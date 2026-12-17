package it.evadid.workbook.support

import it.evadid.core.datastructures.language.control.LanguageMapIdResolver
import it.evadid.core.datastructures.user.User
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.llm.LlmConfiguration
import it.evadid.workbook.abstractions.ExecutionContextInformation

import scala.concurrent.ExecutionContext

case class TestExecutionContext(
    availableExecutionClients: List[ExecutionClient] = Nil,
    languageMapIdResolver: Option[LanguageMapIdResolver] = None,
    futureExecutionContext: ExecutionContext = ExecutionContext.global,
    override val llmConfiguration: Option[LlmConfiguration] = None,
    override val user: Option[User] = None
) extends ExecutionContextInformation
