package it.evadid.workbook.interactions.gpt

import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.language.control.LanguageMapIdResolver
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.distribution.commandTypes.LLMCommands
import it.evadid.core.util.logging.BasicLogger

import scala.concurrent.{ExecutionContext, Future}

private[gpt] object TextInputLlmSupport {
  private given ExecutionContext = ExecutionContext.global

  // Capture the language once; all content and the result use that same locale.
  def resolve(ids: Seq[LanguageMapContentId], resolver: LanguageMapIdResolver): Future[(HumanLanguage, Map[LanguageMapContentId, String])] =
    resolver.languageFuture().flatMap { language =>
      Future.traverse(ids.distinct) { id =>
        resolver.resolveTranslations(id).map { translations =>
          val text = translations.contentIn(language).map(_.asString).orElse(translations.contentIn(English).map(_.asString))
            .filter(value => value != null && value.trim.nonEmpty)
            .getOrElse(throw IllegalArgumentException(s"Missing LLM exercise content: ${id.fullId}"))
          id -> text
        }
      }.map(values => language -> values.toMap)
    }

  def send(request: LLMCommands.FeedbackLlmRequest, executor: ExecutionClient): Future[String] =
    LLMCommands.feedbackLlmCommandFactory.sendCommandTo(executor, request, Some(BasicLogger())).map(_.result)
}
