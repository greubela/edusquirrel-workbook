package it.evadid.workbook.abstractions.scaffolding

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.{AppLanguage, LanguageMap}
import it.evadid.workbook.abstractions.FeedbackEntity
import upickle.default.*

/** A hint about an answer: its `text` in the languages it was written in, who wrote it (the LLM, or the scaffolder's
  * fixed text when the LLM had nothing to describe) and the scaffolder's own `data`, e.g. the conversation with the LLM.
  */
final case class Hint[SA](text: LanguageMap[HumanLanguage], author: FeedbackEntity, data: Option[SA]) {
  /** Whether the LLM wrote it, rather than a fixed text standing in for it. */
  def writtenByLlm: Boolean = author == FeedbackEntity.LlmEntity

  /** This hint, taking from `other` the languages it lacks. */
  def withTranslationsOf(other: Hint[SA]): Hint[SA] = {
    val languages = AppLanguage.humanLanguages

    def in(hint: Hint[SA], language: HumanLanguage) = hint.text.contentIn(language).map(_.asString).filter(_.nonEmpty)

    if languages.forall(language => in(other, language).isEmpty || in(this, language).nonEmpty) then this
    else copy(text = LanguageMap.mapBasedLanguageMap(languages.flatMap(language => in(this, language).orElse(in(other, language))
      .map(language -> _)).toMap))
  }
}

object Hint {
  given [SA: ReadWriter]: ReadWriter[Hint[SA]] = macroRW
}
