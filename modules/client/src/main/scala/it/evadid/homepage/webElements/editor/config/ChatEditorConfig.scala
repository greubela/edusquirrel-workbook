package it.evadid.homepage.webElements.editor.config

import it.evadid.workbook.interactions.gpt.chat.Message
import it.evadid.homepage.webElements.editor.abstractions.WebEditorConfig

case class ChatEditorConfig(drawRight: Message => Boolean) extends WebEditorConfig {

  protected def additionalCssClasses: List[String] = List("chat-editor")

}

object ChatEditorConfig {

  val defaultConfig: ChatEditorConfig = ChatEditorConfig(Message => true)

}
