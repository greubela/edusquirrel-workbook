package it.evadid.homepage.webElements.editor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.commits.TextDraft
import it.evadid.homepage.webElements.editor.config.TextEditorConfig
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** A text answer's field: what is typed is `draft` of the answer, marked as uncommitted by an icon in the field's
  * bottom right corner while it differs from the answer.
  */
final class TextDraftEditor(fullInfo: FullInfo, private[editor] val draft: TextDraft[Unit],
    config: Signal[TextEditorConfig] = Val(TextEditorConfig.defaultConfig)) {

  /** The text area itself, for attributes such as its label. */
  val field: TextArea = textArea(
    rows <-- config.map(_.rowsCount),
    cols <-- config.map(_.colsCount),
    placeholder <-- config.flatMapSwitch(current => fullInfo.signals.textSignal(current.placeholder)),
    cls <-- config.map(_.inputCssClassStr(List("simple-text-editor-textarea"))),
    draft.binders)

  /** What is typed in the field, committed or not. */
  val typed: Signal[String] = draft.text

  /** The field with the uncommitted icon laid over its bottom right corner. */
  val element: HtmlElement = draft.withUncommittedMark(field, fullInfo.signals.textSignal(InteractionEditorLabel.TextEditor("Uncommitted")))
}
