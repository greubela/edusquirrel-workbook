package it.evadid.homepage.webElements.editor.commits

import com.raquo.laminar.api.L.*
import com.raquo.airstream.state.StrictSignal
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.control.DraftText.Commit
import it.evadid.workbook.control.{DraftText, InteractionController}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.sync.UpdateImportance

/** Typed text that stays a draft until it is committed into `answer` by `write`: automatically after a pause in typing,
  * and explicitly when the field is left, on Ctrl+S, on each of `commitRequests`, when the page is hidden and on
  * unmounting ([[DraftCommits]], as [[Commit]] says). A commit writes where the draft differs from the answer, and an
  * explicit one also where `upgradable` (the answer is an automatic commit not yet committed explicitly).
  *
  * When the answer changes from outside, the draft follows [[DraftText.followingText]]: what is typed and not yet
  * committed wins. Views that should follow typing at once read [[text]]; history, sync and grading follow the answer.
  */
final class TextDraft(answer: StrictSignal[String], write: (String, Commit) => Unit, commitRequests: EventStream[Unit],
    upgradable: () => Boolean = () => false) {
  private def current: String = answer.now()

  /** What the field shows, and the answer it was typed on. */
  private val draft = Var(current)
  private val base = Var(current)

  /** What the field shows. */
  val text: Signal[String] = draft.signal

  /** Whether the draft differs from the answer. */
  val pending: Signal[Boolean] = draft.signal.combineWith(answer).map(_ != _).distinct

  /** Writes the draft as `commit` says, where it changed the answer or upgrades an automatic commit. */
  private def commit(commit: Commit): Unit = {
    val typed = draft.now()
    if typed != current || (commit == Commit.Explicit && upgradable()) then write(typed, commit)
  }

  private val commits = DraftCommits[Unit](draft.signal.changes.debounce(DraftCommits.commitDelayMillis).mapToUnit,
    _ => commit(Commit.Automatic), commitRequests, () => commit(Commit.Explicit),
    () => commit(Commit.Explicit), _ => commit(Commit.Explicit))

  /** The field's value and input, its commits and the draft following the answer, for an `input` or `textArea`. */
  val binders: Seq[Modifier[HtmlElement]] = Seq(
    controlled(value <-- draft.signal, onInput.mapToValue --> draft.writer),
    onBlur --> (_ => commit(Commit.Explicit)),
    answer --> { next =>
      draft.update(DraftText.followingText(_, base.now(), next))
      base.set(next)
    }) ++ commits.binders

  /** `field` with the uncommitted icon (named `hint`) laid over its bottom right corner while the draft is pending. */
  def withUncommittedMark(field: HtmlElement, hint: Signal[String]): HtmlElement =
    div(cls := "text-draft-field",
      field,
      span(cls := "text-draft-field__uncommitted", hidden <-- pending.map(!_), title <-- hint, aria.label <-- hint,
        role := "img",
        UiIcon.Uncommitted.element))
}

object TextDraft {
  /** A draft of the text `get` reads from `interaction`'s answer, committed with the commit's importance by `set` on
    * the answer at that moment, so several drafts may edit parts of one answer. An explicit commit upgrades an answer
    * whose latest step is MINOR (an automatic commit).
    */
  def ofAnswer[F <: InteractionFormat](interactions: InteractionController, interaction: WorkbookInteractionElement[F],
      get: InteractionFormat.State[F] => String,
      set: (InteractionFormat.State[F], String) => InteractionFormat.State[F]): TextDraft =
    TextDraft(interactions.answerSignal(interaction).mapLazy(get),
      (typed, commit) => interactions.setStateFromUserInteraction(interaction,
        set(interactions.currentValue(interaction), typed), commit.importance),
      interactions.commitRequests(interaction),
      () => interactions.currentState(interaction).updateImportance == UpdateImportance.MINOR)
}
