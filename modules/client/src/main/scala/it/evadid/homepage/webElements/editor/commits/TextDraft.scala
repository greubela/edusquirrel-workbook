package it.evadid.homepage.webElements.editor.commits

import com.raquo.laminar.api.L.*
import com.raquo.airstream.state.StrictSignal
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.control.DraftText.Commit
import it.evadid.workbook.control.{DraftText, InteractionController}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.sync.UpdateImportance

/** Typed text that stays a draft until it is committed into `answer` by `write`: automatically after a pause in typing
  * (`pause`), and explicitly when the field is left, on Ctrl+S, on each of `commitRequests`, when the page is hidden, on
  * unmounting ([[DraftCommits]], as [[Commit]] says) and on [[flush]]. A commit writes where the draft differs from the
  * answer (`same` tells texts that show the same answer), and an explicit one also where `upgradable` (the answer is an
  * automatic commit not yet committed explicitly).
  *
  * When the answer changes from outside, the draft follows it ([[DraftText.followingText]]), also where something was
  * typed and not yet committed. Views that should follow typing at once read [[text]]; history, sync and grading follow the answer.
  * A field binds [[binders]]; a native editor that keeps its own document reports it with [[typed]], shows [[text]]
  * and binds [[commitBinders]].
  */
final class TextDraft(answer: StrictSignal[String], write: (String, Commit) => Unit, commitRequests: EventStream[Unit],
    upgradable: () => Boolean = () => false, same: (String, String) => Boolean = _ == _,
    pause: Int = DraftCommits.commitDelayMillis) {
  private def current: String = answer.now()

  /** What the field shows and the answer it last followed, in one Var: following the answer and typing are functions
    * of both, applied in whatever order the transactions run.
    */
  private val draft = Var(TextDraft.Typed(current, current))

  /** What the field shows. */
  val text: Signal[String] = draft.signal.map(_.shown).distinct

  /** Whether the draft differs from the answer. */
  val pending: Signal[Boolean] = text.combineWith(answer).map(!same(_, _)).distinct

  /** Whether the draft differs from the answer now. */
  def uncommitted: Boolean = !same(draft.now().shown, current)

  /** What was typed, by an editor that keeps its own document. */
  def typed(text: String): Unit = draft.update(_.copy(shown = text))

  /** Commits the draft now, as an explicit commit; an editor holding this draft calls it before it commits itself. */
  def flush(): Unit = commit(Commit.Explicit)

  /** Writes the draft as `commit` says, where something was typed on the answer it follows and it changes the answer,
    * or where it upgrades an automatic commit. A draft not typed on is never written: it may not have followed an
    * outside change of the same transaction yet. The draft then is the answer it was typed on, so it follows the next
    * outside change (also one made while unmounted).
    */
  private def commit(commit: Commit): Unit = {
    val TextDraft.Typed(typedText, base) = draft.now()
    if (!same(typedText, base) && !same(typedText, current)) || (commit == Commit.Explicit && upgradable()) then
      write(typedText, commit)
    if !same(typedText, base) then draft.update(now => if now.shown == typedText then now.copy(base = typedText) else now)
  }

  private val commits = DraftCommits[Unit](text.changes.debounce(pause).mapToUnit,
    _ => commit(Commit.Automatic), commitRequests, () => commit(Commit.Explicit),
    () => commit(Commit.Explicit), _ => commit(Commit.Explicit))

  /** The commits and the draft following the answer, for the element holding what is typed (capturing blur, which
    * does not bubble from a native editor's inner element).
    */
  val commitBinders: Seq[Modifier[HtmlElement]] = Seq(
    onBlur.useCapture --> (_ => commit(Commit.Explicit)),
    // Follows the answer as it is when the update applies: updates queued by observers may apply out of order.
    answer --> (_ => draft.update(now => TextDraft.Typed(DraftText.followingText(now.shown, current, same), current)))
  ) ++ commits.binders

  /** The field's value and input with its [[commitBinders]], for an `input` or `textArea`. */
  val binders: Seq[Modifier[HtmlElement]] =
    controlled(value <-- text, onInput.mapToValue --> (typed(_))) +: commitBinders

  /** `field` with the uncommitted icon (named `hint`) laid over its bottom right corner while the draft is pending. */
  def withUncommittedMark(field: HtmlElement, hint: Signal[String]): HtmlElement =
    div(cls := "text-draft-field",
      field,
      span(cls := "text-draft-field__uncommitted", hidden <-- pending.map(!_), title <-- hint, aria.label <-- hint,
        role := "img",
        UiIcon.Uncommitted.element))
}

object TextDraft {
  /** The text `shown` and the answer it last followed (`base`): what differs from it was typed. */
  private final case class Typed(shown: String, base: String)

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

  /** A draft of `target`, written to it where it differs (`same`) and followed where it changes: for editors bound to a
    * `Var[String]` whose owner decides how a change is recorded.
    */
  def into(target: Var[String], same: (String, String) => Boolean = _ == _, pause: Int = DraftCommits.commitDelayMillis): TextDraft =
    TextDraft(target.signal, (typed, _) => if !same(target.now(), typed) then target.set(typed), EventStream.empty,
      same = same, pause = pause)
}
