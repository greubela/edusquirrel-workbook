package it.evadid.workbook.interactions.gpt

import upickle.default.*

case class LlmConfiguration(endpoint: String, model: String, apiKey: Option[String], maxTokens: Option[Int] = None) derives ReadWriter {
  override def toString: String = s"LlmConfiguration($endpoint,$model,apiKey=redacted,maxTokens=$maxTokens)"
}

object LlmConfiguration {
  val defaultEndpoint: String = "https://api.openai.com/v1/chat/completions"
  /** OpenAI models in the order they are tried (checked against OpenAI's deprecations in December 2026): the
    * everyday GPT-6.2 model, then smaller ones; all support Chat Completions. A session's own configuration takes
    * one model and starts from the first.
    */
  val defaultModels: Seq[String] = Seq("gpt-6.2-sol", "gpt-6.1-terra", "gpt-6-luna")
}
