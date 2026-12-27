package it.evadid.workbook.abstractions.scaffolding

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.{AppLanguage, LanguageMap}
import it.evadid.workbook.abstractions.FeedbackEntity
import upickle.default.*

/** What a hint request asks besides the task: a hint on the current answer, or the answer to the learner's question. A
  * hint records the request it answers ([[Hint.request]]).
  */
enum HintRequest {
  /** A hint on the answer as it is; an unchanged answer reuses its recorded hint. */
  case OfAnswer
  /** The learner's question `text`; every question is asked anew. */
  case Question(text: String)
}

object HintRequest {
  /** Requests as saved, e.g. `{"$type":"question","text":"Warum?"}`. */
  given ReadWriter[HintRequest] = readwriter[ujson.Value].bimap[HintRequest]({
    case OfAnswer => ujson.Obj("$type" -> "ofAnswer")
    case Question(text) => ujson.Obj("$type" -> "question", "text" -> text)
  }, json => json("$type").str match {
    case "ofAnswer" => OfAnswer
    case "question" => Question(json("text").str)
    case other => throw IllegalArgumentException(s"Unknown hint request $other")
  })
}

/** A hint of the task: its `text` in the languages it was written in, who wrote it (the LLM, or the scaffolder's fixed
  * text when the LLM had nothing to describe), the scaffolder's own `data`, e.g. the conversation with the LLM, and the
  * `request` it answers. Its record names the latest answer when it was written
  * ([[it.evadid.workbook.abstractions.feedback.FeedbackRecord.state]]).
  */
final case class Hint[SA](text: LanguageMap[HumanLanguage], author: FeedbackEntity, data: Option[SA],
    request: HintRequest = HintRequest.OfAnswer) {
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
