package it.evadid.workbook.interactions.gpt

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.{LanguageMapContentId, LanguageTexts}
import it.evadid.core.datastructures.state.observable.ObservableValue
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.workbook.interactions.gpt.LLMCommands
import it.evadid.core.util.logging.BasicLogger

import scala.concurrent.{ExecutionContext, Future}

private[gpt] object TextInputLlmSupport {
  private given ExecutionContext = ExecutionContext.global

  /** The texts of `ids` from one reading of `texts`, so all content and the result share its language. */
  def resolve(ids: Seq[LanguageMapContentId], texts: Option[ObservableValue[LanguageTexts]]): Future[(HumanLanguage, Map[LanguageMapContentId, String])] =
    texts.fold(Future.failed(IllegalArgumentException("LLM feedback needs the language-map texts.")))(_.currentValueOrWaitForUpdate.map { current =>
      current.human -> ids.distinct.map(id => id -> current.contentOption(id).map(_.asString).filter(_.trim.nonEmpty)
        .getOrElse(throw IllegalArgumentException(s"Missing LLM exercise content: ${id.fullId}"))).toMap
    })

  def send(request: LLMCommands.FeedbackLlmRequest, executor: ExecutionClient): Future[String] =
    LLMCommands.feedbackLlmCommandFactory.sendCommandTo(executor, request, Some(BasicLogger())).map(_.result)
}
