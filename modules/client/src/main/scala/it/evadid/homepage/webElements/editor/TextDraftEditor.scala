package it.evadid.homepage.webElements.editor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.commits.TextDraft
import it.evadid.homepage.webElements.editor.config.TextEditorConfig
import it.evadid.workbook.abstractions.{InteractionEditorLabel, InteractionFormat, WorkbookInteractionElement}

/** A text answer's field: what is typed is a [[TextDraft]] of the answer of `interaction`, marked as uncommitted by an
  * icon in the field's bottom right corner while it differs from the answer.
  */
final class TextDraftEditor[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F],
    config: Signal[TextEditorConfig] = Val(TextEditorConfig.defaultConfig))(using text: InteractionFormat.State[F] =:= String) {
  private[editor] val draft = TextDraft.ofAnswer(fullInfo.interactions, interaction, text(_), (_, typed) => text.flip(typed))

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
