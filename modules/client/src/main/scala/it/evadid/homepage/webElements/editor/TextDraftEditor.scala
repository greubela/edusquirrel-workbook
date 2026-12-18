package it.evadid.homepage.webElements.editor

import com.raquo.laminar.api.L.*
import it.evadid.workbook.control.DraftText
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.commits.DraftCommits
import it.evadid.homepage.webElements.editor.config.TextEditorConfig
import it.evadid.workbook.abstractions.{InteractionEditorLabel, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.basic.TextInteraction.Commit

/** A text answer's field: what is typed stays a draft until it is committed into the answer of `interaction`
  * ([[DraftCommits]], as [[Commit]] says): automatically a second after typing stops, and when the field is left,
  * on Ctrl+S, on a commit request (checking, asking for a hint, navigating the history), when the page is hidden
  * and on unmounting. Typing alone records nothing. While the draft differs from the answer, an icon in the field's bottom right
  * corner marks it as uncommitted.
  *
  * An outside change of the answer (a reset, another device) replaces the draft where it was the answer before; a
  * draft typed on that answer stays, uncommitted against the new one.
  */
final class TextDraftEditor[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F],
    config: Signal[TextEditorConfig] = Val(TextEditorConfig.defaultConfig))(using text: InteractionFormat.State[F] =:= String) {
  private val interactions = fullInfo.interactions
  private val stored = interactions.answerSignal(interaction)

  private def current: String = text(stored.now())

  private val answer: Signal[String] = stored.map(text(_))

  /** What the field shows, and the answer it was typed on. */
  private val draft = Var(current)
  private val base = Var(current)
  /** Whether the answer is an automatic commit not yet committed explicitly, which an explicit commit upgrades. */
  private val automaticallyCommitted = Var(false)

  /** Whether the draft differs from the answer. */
  val pending: Signal[Boolean] = draft.signal.combineWith(answer).map(_ != _).distinct

  /** Writes the draft as `commit` says, where it changed the answer or upgrades an automatic commit. */
  private def commit(commit: Commit): Unit = {
    val typed = draft.now()
    val upgrade = commit == Commit.Explicit && automaticallyCommitted.now()
    if typed != current || upgrade then {
      interactions.setStateFromUserInteraction(interaction, text.flip(typed), commit.importance)
      automaticallyCommitted.set(commit == Commit.Automatic)
    }
  }

  private val commits = DraftCommits[Unit](draft.signal.changes.debounce(DraftCommits.commitDelayMillis).mapToUnit,
    _ => commit(Commit.Automatic), interactions.commitRequests(interaction), () => commit(Commit.Explicit),
    () => commit(Commit.Explicit), _ => commit(Commit.Explicit))

  /** The text area itself, for attributes such as its label. */
  val field: TextArea = textArea(
    rows <-- config.map(_.rowsCount),
    cols <-- config.map(_.colsCount),
    placeholder <-- config.flatMapSwitch(current => fullInfo.signals.textSignal(current.placeholder)),
    cls <-- config.map(_.inputCssClassStr(List("simple-text-editor-textarea"))),
    controlled(value <-- draft.signal, onInput.mapToValue --> draft.writer),
    onBlur --> (_ => commit(Commit.Explicit)),
    // The draft follows the answer as every draft does (DraftText); one typed but not yet committed on the
    // previous answer stays, since only text has valid uncommitted drafts.
    answer --> { next =>
      if draft.now() == base.now() then draft.update(DraftText.following[String](_, next, identity, Some(_)))
      base.set(next)
    },
    commits.binders)

  /** The field with the uncommitted icon laid over its bottom right corner. */
  val element: HtmlElement = {
    val hint = fullInfo.signals.textSignal(InteractionEditorLabel.TextEditor("Uncommitted"))
    div(cls := "simple-text-editor-field",
      field,
      span(cls := "simple-text-editor-field__uncommitted", hidden <-- pending.map(!_), title <-- hint, aria.label <-- hint,
        role := "img",
        svg.svg(svg.viewBox := "0 0 16 16", aria.hidden := true,
          svg.path(svg.fill := "currentColor",
            svg.d := "M2 11.6V14h2.4l7.1-7.1-2.4-2.4L2 11.6zm11.8-6.5a.6.6 0 0 0 0-.9l-1.5-1.5a.6.6 0 0 0-.9 0l-1.2 1.2 2.4 2.4 1.2-1.2z"))))
  }
}
