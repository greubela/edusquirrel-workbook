package it.evadid.workbook.history

import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.history.events.{AnswerChangedEvent, AnswerRestoredEvent, EventId}
import it.evadid.workbook.sync.UpdateImportance
import java.time.Instant

/** Where the current answer stands among the answers a student wrote, and where the history buttons lead: reset (the
  * exercise's default), back, forward and latest. Each is an [[AnswerNavigation.Target]] to restore
  * ([[AnswerRestoredEvent]]), or `None` where the button has nowhere to go.
  *
  * The steps are the written answers in time order: MINOR and MAJOR changes, an answer written several times in a
  * row counted once (its latest event). Restorations, resets and DEFAULT answers are no steps, so «latest» is the last
  * answer written, never a return. A TEMPORARY change (typed, not yet committed) that is the current answer is a
  * `draft` after the steps; leaving it records it as a step first ([[leavingDraft]]), so going back never loses it.
  * `position` is the current answer's step, `-1` at the default and `steps.size` at a draft.
  */
final case class AnswerNavigation[S](steps: Vector[AnswerNavigation.Step[S]], position: Int, current: S, default: S,
    draft: Option[S]) {

  import AnswerNavigation.Target

  private def step(index: Int): Option[Target[S]] = steps.lift(index).map(found => Target(Some(found.eventId), found.value))

  /** The default, unless the answer already is it. */
  def reset: Option[Target[S]] = Option.when(current != default)(Target(None, default))

  /** The step before the current one; before the first, the default. */
  def back: Option[Target[S]] = if position < 0 then None else if position == 0 then reset else step(position - 1)

  /** The step after the current one. */
  def forward: Option[Target[S]] = if position + 1 < steps.size then step(position + 1) else None

  /** The last written answer, unless it is the current one. */
  def latest: Option[Target[S]] = if position < steps.size - 1 then step(steps.size - 1) else None

  /** The draft to record as a MINOR answer before restoring another, so that it stays a step. */
  def leavingDraft: Option[S] = draft
}

object AnswerNavigation {
  /** A written answer: its event and value. */
  final case class Step[S](eventId: EventId, value: S)

  /** What a button restores: a written answer (`restoredFrom`), or the default (`None`). */
  final case class Target[S](restoredFrom: Option[EventId], value: S)

  /** `history` with its answer restored to where `choose` leads from it, as a MINOR restoration at `timestamp`; a draft
    * being left is recorded just before as a MINOR answer. Unchanged where `choose` leads nowhere.
    */
  def restoring[F <: InteractionFormat](history: InteractionHistory[F], default: InteractionFormat.State[F],
      choose: AnswerNavigation[InteractionFormat.State[F]] => Option[Target[InteractionFormat.State[F]]],
      timestamp: Instant): InteractionHistory[F] = {
    val navigation = of(history, default)
    choose(navigation).fold(history) { target =>
      val kept = navigation.leavingDraft.fold(history)(draft =>
        history.addState(InteractionState(draft, UpdateImportance.MINOR, timestamp.minusNanos(1))))
      kept.addEvent(AnswerRestoredEvent(target.value, target.restoredFrom, timestamp, UpdateImportance.MINOR))
    }
  }

  def of[F <: InteractionFormat](history: InteractionHistory[F], default: InteractionFormat.State[F]): AnswerNavigation[InteractionFormat.State[F]] = {
    val found = history.answerPlaces
    AnswerNavigation(found.steps, found.position, found.current.getOrElse(default), default, found.draft)
  }

  /** What a history alone decides of its [[AnswerNavigation]]: its steps, where its answer stands among them and that
    * answer, `None` for none recorded. Derived once per history ([[InteractionHistory.answerPlaces]]), since every view
    * of an answer asks for it again on every change of the answers.
    */
  private[history] final case class Places[S](steps: Vector[Step[S]], position: Int, current: Option[S], draft: Option[S])

  private[history] def placesOf[F <: InteractionFormat](history: InteractionHistory[F]): Places[InteractionFormat.State[F]] = {
    val ordered = history.answerEvents.toVector.sortBy(InteractionHistory.order)
    val written = ordered.collect {
      case event: AnswerChangedEvent[F] if event.updateImportance == UpdateImportance.MINOR || event.updateImportance == UpdateImportance.MAJOR =>
        Step(event.eventId, event.newState)
    }
    // An answer written several times in a row is one step: its latest event.
    val steps = written.zipWithIndex.collect { case (found, index) if written.lift(index + 1).forall(_.value != found.value) => found }

    // An event not loaded (a time-bounded read) or cleaned is found by its answer; else it is older than every step.
    def indexOf(id: EventId, value: InteractionFormat.State[F]): Int = {
      val byId = steps.indexWhere(_.eventId == id)
      if byId >= 0 then byId else steps.lastIndexWhere(_.value == value)
    }

    ordered.lastOption match {
      case Some(event: AnswerRestoredEvent[F]) =>
        Places(steps, event.restoredFrom.fold(-1)(indexOf(_, event.newState)), Some(event.newState), None)
      case Some(event: AnswerChangedEvent[F]) if event.updateImportance == UpdateImportance.DEFAULT =>
        Places(steps, -1, Some(event.newState), None)
      case Some(event: AnswerChangedEvent[F]) if event.updateImportance == UpdateImportance.TEMPORARY =>
        if steps.lastOption.exists(_.value == event.newState) then Places(steps, steps.size - 1, Some(event.newState), None)
        else Places(steps, steps.size, Some(event.newState), Some(event.newState))
      case Some(event) => Places(steps, indexOf(event.eventId, event.newState), Some(event.newState), None)
      case None => Places(steps, -1, None, None)
    }
  }
}
