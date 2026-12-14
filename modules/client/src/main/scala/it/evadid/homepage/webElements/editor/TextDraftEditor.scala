package it.evadid.homepage.webElements.editor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.commits.DraftCommits
import it.evadid.homepage.webElements.editor.config.TextEditorConfig
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.basic.TextInteraction.Commit

/** A text answer's field: what is typed stays a draft until it is committed into the answer of `interaction`
  * ([[DraftCommits]], as [[Commit]] says): automatically a second after typing stops, and when the field is left,
  * on Ctrl+S, on a commit request (checking, asking for a hint, navigating the history), when the page is hidden
  * and on unmounting. Typing alone records nothing. While the draft differs from the answer, the field is framed as
  * uncommitted.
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

  val element: HtmlElement = textArea(
    rows <-- config.map(_.rowsCount),
    cols <-- config.map(_.colsCount),
    placeholder <-- config.flatMapSwitch(current => fullInfo.signals.textSignal(current.placeholder)),
    cls <-- config.map(_.inputCssClassStr(List("simple-text-editor-textarea"))),
    cls("simple-text-editor-textarea--uncommitted") <-- pending,
    controlled(value <-- draft.signal, onInput.mapToValue --> draft.writer),
    onBlur --> (_ => commit(Commit.Explicit)),
    answer --> { next =>
      if draft.now() == base.now() then draft.set(next)
      base.set(next)
    },
    commits.binders)
}
