package it.evadid.workbook.support

import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}
import it.evadid.core.datastructures.language.control.LanguageMapIdResolver
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.workbook.abstractions.ExecutionContextInformation

import scala.concurrent.ExecutionContext

case class TestExecutionContext(
    availableExecutionClients: List[ExecutionClient] = Nil,
    languageMapIdResolver: Option[LanguageMapIdResolver] = None,
    language: () => HumanLanguage = () => English,
    futureExecutionContext: ExecutionContext = ExecutionContext.global,
    override val llmConfiguration: Option[it.evadid.llm.LlmConfiguration] = None,
    override val user: Option[it.evadid.core.datastructures.user.User] = None
) extends ExecutionContextInformation {
  override def getCurrentLanguage: HumanLanguage = language()
}
