package it.evadid.homepage.webElements.editor.commits

import com.raquo.airstream.core.Transaction
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.control.DraftText.Commit
import it.evadid.workbook.control.{DraftText, InteractionController}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.sync.UpdateImportance

/** Typed text that stays a draft until it is committed to its place by `write`: automatically after a pause in typing
  * (`pause`; at once without one), and explicitly when the field is left, on Ctrl+S, on each of `commitRequests`, when
  * the page is hidden, on unmounting ([[DraftCommits]], as [[Commit]] says) and on [[flush]]. A commit writes where
  * something `committable` was typed and it changes the text at the draft's place (`same(draft, stored)`: the draft
  * writes the text stored there), and an explicit one also where `upgradable` (the answer is an automatic commit not
  * yet committed explicitly).
  *
  * A draft belongs to the place `L` it was typed at: `place` is the place the view shows now, `read` the text at a
  * place now (`None` once the place is gone), `changes` changes with either. For a field the place never changes
  * (`Unit`); a code editor shows one owner after another. When the text at the draft's place changes from outside, the
  * draft follows [[DraftText.followingText]]: what was typed merges with the change, winning on the lines both
  * changed; a draft that is not `committable` is replaced. When the view shows another place, the draft is committed
  * to its own place first; while the view shows a place that is gone, the last text stays and nothing typed is written.
  *
  * Views that should follow typing at once read [[text]], costly ones [[settled]]; history, sync and grading follow the
  * answer. A field binds [[binders]]; a native editor that keeps its own document reports it with [[typed]], shows
  * [[text]] and binds [[commitBinders]].
  */
final class TextDraft[L](place: () => L, read: L => Option[String], changes: Signal[Any],
    write: (L, String, Commit) => Unit, commitRequests: EventStream[Unit], upgradable: () => Boolean = () => false,
    val same: (String, String) => Boolean = _ == _, pause: Int = DraftCommits.commitDelayMillis,
    committable: String => Boolean = _ => true) {

  import TextDraft.Typed

  private def opened: Typed[L] = {
    val at = place()
    val text = read(at).getOrElse("")
    Typed(at, text, text, written = false)
  }

  /** What the field shows, the answer at its place it last followed and that place, in one Var: following the answer and
    * typing are functions of the three, applied in whatever order the transactions run.
    */
  private val draft = Var(opened)

  /** What the field shows. */
  val text: Signal[String] = draft.signal.map(_.shown).distinct

  /** What the field shows once typing rests: the text as last committed or taken from its place (at first, what the
    * field shows), so what is typed counts once a commit (the typing pause, [[flush]]) writes it. While nothing typed
    * can be written (its place is gone), it stays. Views too costly to follow every keystroke read it.
    */
  val settled: Signal[String] =
    draft.signal.scanLeft(_.shown)((last, now) => if now.shown == now.base then now.shown else last).distinct

  /** Whether the draft differs from the text at its place now. */
  def uncommitted: Boolean = {
    val now = draft.now()
    read(now.place).exists(!same(now.shown, _))
  }

  /** Whether the draft cannot be committed (`committable`), such as a number that does not read. */
  val invalid: Signal[Boolean] = text.map(!committable(_)).distinct

  /** Whether the draft differs from the text at its place. */
  val pending: Signal[Boolean] = draft.signal.combineWith(changes).map((_, _) => uncommitted).distinct

  /** What was typed, by an editor that keeps its own document. */
  def typed(text: String): Unit = {
    draft.update(_.copy(shown = text, written = false))
    // Without a pause, in a transaction of its own: after the update even where typing is reported within one.
    if pause == 0 then new Transaction(_ => commit(draft.now(), Commit.Automatic))
  }

  /** Commits the draft now, as an explicit commit; an editor holding this draft calls it before it commits itself. */
  def flush(): Unit = commit(draft.now(), Commit.Explicit)

  /** Writes what was typed in `from` to its place as `commit` says, merged with the text there now, or upgrades an
    * automatic commit; a place that is gone drops it. Only typed text is written: a draft may not have followed an
    * outside change of the same transaction yet. The draft is then that text, so it follows the next outside change
    * (also one made while unmounted).
    */
  private def commit(from: Typed[L], commit: Commit): Unit = read(from.place).foreach { current =>
    val wasTyped = committable(from.shown) && !same(from.shown, from.base)
    val merged = if wasTyped then DraftText.followingText(from.shown, from.base, current, same) else current
    if wasTyped then draft.update(now => if now.place == from.place && now.shown == from.shown then Typed(from.place, merged, merged, written = true) else now)
    if (wasTyped && !same(merged, current)) || (commit == Commit.Explicit && upgradable()) then write(from.place, merged, commit)
  }

  private val commits = DraftCommits[Unit](if pause == 0 then EventStream.empty else text.changes.debounce(pause).mapToUnit,
    _ => commit(draft.now(), Commit.Automatic), commitRequests, () => flush(), () => flush(), _ => flush())

  /** The draft following what the view shows: the text at its place, or another place once the draft is committed to
    * its own. Text it wrote stays while the text there is the same (`same`), also under a new place (a renamed owner);
    * text only read, or that cannot be committed, is replaced. Read when the update applies: updates queued by observers may apply out of order.
    */
  private def follow(now: Typed[L]): Typed[L] = {
    val at = place()
    read(at).fold(Typed(at, now.shown, now.shown, written = false)) { next =>
      if now.written && same(now.shown, next) then now.copy(place = at, base = next)
      else if now.place != at || now.shown == now.base || !committable(now.shown) then Typed(at, next, next, written = false)
      else Typed(at, DraftText.followingText(now.shown, now.base, next, same), next, written = false)
    }
  }

  /** The commits and the draft following the view, for the element holding what is typed (capturing blur, which does
    * not bubble from a native editor's inner element).
    */
  val commitBinders: Seq[Modifier[HtmlElement]] = Seq(
    onBlur.useCapture --> (_ => flush()),
    changes --> { _ =>
      val before = draft.now()
      if before.place != place() then commit(before, Commit.Explicit)
      draft.update(follow)
    }
  ) ++ commits.binders

  /** The field's value and input with its [[commitBinders]], for an `input` or `textArea`. */
  val binders: Seq[Modifier[HtmlElement]] =
    Seq(controlled(value <-- text, onInput.mapToValue --> (typed(_))), aria.invalid <-- invalid.map(_.toString)) ++ commitBinders

  /** `field` with the uncommitted icon (named `hint`) laid over its bottom right corner while the draft is pending. */
  def withUncommittedMark(field: HtmlElement, hint: Signal[String]): HtmlElement =
    div(cls := "text-draft-field",
      field,
      span(cls := "text-draft-field__uncommitted", hidden <-- pending.map(!_), title <-- hint, aria.label <-- hint,
        role := "img",
        UiIcon.Uncommitted.element))
}

object TextDraft {
  /** The text `shown` at `place` and the text there it last followed (`base`): what differs from it was typed;
    * `written` while `shown` is text this draft wrote, kept while the place holds the same text.
    */
  private final case class Typed[L](place: L, shown: String, base: String, written: Boolean)

  /** A draft of the text `get` reads from `interaction`'s answer, committed with the commit's importance by `set` on
    * the answer at that moment, so several drafts may edit parts of one answer. An explicit commit upgrades an answer
    * whose latest step is MINOR (an automatic commit).
    */
  def ofAnswer[F <: InteractionFormat](interactions: InteractionController, interaction: WorkbookInteractionElement[F],
      get: InteractionFormat.State[F] => String,
      set: (InteractionFormat.State[F], String) => InteractionFormat.State[F]): TextDraft[Unit] =
    TextDraft(() => (), _ => Some(get(interactions.currentValue(interaction))), interactions.answerSignal(interaction),
      (_, typed, commit) => interactions.setStateFromUserInteraction(interaction,
        set(interactions.currentValue(interaction), typed), commit.importance),
      interactions.commitRequests(interaction),
      () => interactions.currentState(interaction).updateImportance == UpdateImportance.MINOR)

  /** A draft of the value `get` reads from `target`, shown by `show` and written by `set` where it reads (`parse`):
    * text that does not read stays in the field and is replaced by the next outside change. Text reading as the
    * stored value is kept (`0.50` for `0.5`). Without a pause by default: a value is written as it is typed.
    */
  def ofValue[A, V](target: Var[A], get: A => V, set: (A, V) => A, show: V => String, parse: String => Option[V],
      pause: Int = 0): TextDraft[Unit] =
    TextDraft(() => (), _ => Some(show(get(target.now()))), target.signal,
      (_, typed, _) => parse(typed).foreach(value => target.update(set(_, value))), EventStream.empty,
      same = (draft, stored) => draft == stored || parse(draft).exists(value => parse(stored).contains(value)),
      pause = pause, committable = parse(_).nonEmpty)

  /** A draft of `target`, written to it where it differs (`same`): for editors bound to a `Var[String]` whose owner
    * decides how a change is recorded.
    */
  def into(target: Var[String], same: (String, String) => Boolean = _ == _,
      pause: Int = DraftCommits.commitDelayMillis): TextDraft[Unit] =
    TextDraft(() => (), _ => Some(target.now()), target.signal,
      (_, typed, _) => if !same(target.now(), typed) then target.set(typed), EventStream.empty, same = same, pause = pause)
}
