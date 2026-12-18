package it.evadid.homepage.webElements.editor

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.homepage.webElements.editor.config.TextEditorConfig

/** A text area bound to `answer`; `config` (size, placeholder, font) is fixed for its lifetime. */
final case class SimpleTextEditor(
    fullInfo: FullInfo,
    answer: Var[String],
    config: TextEditorConfig = TextEditorConfig.defaultConfig,
) extends Editor[String] {

  override def getDomElement(): Element = domElement

  private val domElement: Element = textArea(
    rows := config.rowsCount,
    cols := config.colsCount,
    placeholder <-- fullInfo.signals.textSignal(config.placeholder),
    cls := config.inputCssClassStr(List("simple-text-editor-textarea")),
    controlled(
      value <-- answer.signal,
      onInput.mapToValue --> answer.writer
    )
  )

}
