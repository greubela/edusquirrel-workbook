package it.evadid.workbook.history

import it.evadid.workbook.abstractions.{InteractionFormat, StateReference}
import it.evadid.workbook.history.events.{AnswerRestoredEvent, EventId, EventKind, EventMetadata, Restoration}
import it.evadid.workbook.sync.UpdateImportance
import java.time.Instant

/** Where the current answer stands among the answers a student wrote, and where the history buttons lead: reset (the
  * exercise's default), back, forward and latest. Each is an [[AnswerNavigation.Target]] to restore
  * ([[AnswerRestoredEvent]]), or `None` where the button has nowhere to go.
  *
  * The steps are the written answers in time order, known by their metadata whether their content is held or not
  * ([[it.evadid.workbook.history.HistoryHolding]]): MINOR and MAJOR changes, an answer written several times in a row
  * (the same reference) counted once (its latest event). Restorations, resets and DEFAULT answers are no steps, so
  * «latest» is the last answer written, never a return. A TEMPORARY change (typed, not yet committed) that is the current answer is a
  * `draft` after the steps; leaving it records it as a step first ([[leavingDraft]]), so going back never loses it.
  * `position` is the current answer's step, `-1` at the default and `steps.size` at a draft. `atDefault` compares
  * references, not values as [[it.evadid.workbook.reports.InteractionReport.interacted]] does, since the latest answer
  * may be known by its metadata alone.
  */
final case class AnswerNavigation[S](steps: Vector[AnswerNavigation.Step[S]], position: Int, current: S, atDefault: Boolean,
    draft: Option[S]) {

  import AnswerNavigation.Target

  private def step(index: Int): Option[Target] = steps.lift(index).map(found => Target(Some(found.eventId)))

  /** The default, unless the answer already is it. */
  def reset: Option[Target] = Option.when(!atDefault)(Target(None))

  /** The step before the current one; before the first, the default. */
  def back: Option[Target] = if position < 0 then None else if position == 0 then reset else step(position - 1)

  /** The step after the current one. */
  def forward: Option[Target] = if position + 1 < steps.size then step(position + 1) else None

  /** The last written answer, unless it is the current one. */
  def latest: Option[Target] = if position < steps.size - 1 then step(steps.size - 1) else None

  /** The draft to record as a MINOR answer before restoring another, so that it stays a step. */
  def leavingDraft: Option[S] = draft
}

object AnswerNavigation {
  /** A written answer: its event, when it was written, and its value where its content is held. */
  final case class Step[S](eventId: EventId, at: Instant, value: Option[S])

  /** What a button restores: a written answer (`restoredFrom`), or the default (`None`). */
  final case class Target(restoredFrom: Option[EventId])

  /** A restoration recorded before the content it restores is held: it is the current answer by its metadata at once,
    * and becomes an [[AnswerRestoredEvent]] under `eventId` once that content is loaded; until then the shown answer
    * stays and nothing of it is stored.
    */
  final case class PendingRestoration(eventId: EventId, restoredFrom: EventId, timestamp: Instant) {
    def metadata(reference: Option[StateReference]): EventMetadata =
      EventMetadata(eventId, timestamp, EventKind.Answer, UpdateImportance.MINOR, reference, Some(Restoration(Some(restoredFrom))))

    /** The restoration, once `history` holds the answer it returns to. */
    def resolvedIn[F <: InteractionFormat](history: InteractionHistory[F]): Option[AnswerRestoredEvent[F]] =
      history.answerEvents.find(_.eventId == restoredFrom).map(answer =>
        AnswerRestoredEvent(answer.newState, Some(restoredFrom), timestamp, UpdateImportance.MINOR, eventId))
  }

  /** `history` with its answer restored to where `choose` leads among `known` (every event known, [[of]]), as a MINOR
    * restoration at `timestamp`; a draft being left is recorded just before as a MINOR answer. A written answer whose
    * content is not held is restored as a [[PendingRestoration]]. Unchanged where `choose` leads nowhere.
    */
  def restoring[F <: InteractionFormat](history: InteractionHistory[F], known: Iterable[EventMetadata], default: InteractionFormat.State[F],
      choose: AnswerNavigation[InteractionFormat.State[F]] => Option[Target],
      timestamp: Instant): (InteractionHistory[F], Option[PendingRestoration]) = {
    val navigation = of(history, known, default)
    choose(navigation).fold((history, None)) { target =>
      val kept = navigation.leavingDraft.fold(history)(draft =>
        history.addState(InteractionState(draft, UpdateImportance.MINOR, timestamp.minusNanos(1))))
      target.restoredFrom match {
        case None => (kept.addEvent(AnswerRestoredEvent(default, None, timestamp, UpdateImportance.MINOR)), None)
        case Some(id) =>
          val pending = PendingRestoration(EventId.random(), id, timestamp)
          pending.resolvedIn(kept).fold((kept, Some(pending)))(restored => (kept.addEvent(restored), None))
      }
    }
  }

  /** The navigation's steps among `answers` (answer events in [[EventMetadata.order]]): the written answers (MINOR or
    * MAJOR, restoring none), an answer written several times in a row as one step, its latest event. The one rule of
    * what back and forward step through, also for what [[HistoryHolding]] keeps around a restoration.
    */
  def stepsAmong(answers: Vector[EventMetadata]): Vector[EventMetadata] = {
    val written = answers.filter(event => event.restoredFrom.isEmpty &&
      (event.importance == UpdateImportance.MINOR || event.importance == UpdateImportance.MAJOR))
    written.zipWithIndex.collect { case (found, index) if written.lift(index + 1).forall(!same(_, found)) => found }
  }

  /** The index among `steps` ([[stepsAmong]]) of the event `id`; an event that is no step (merged into a later one,
    * not loaded or cleaned) is found by its answer `reference`; -1 where neither is found (older than every step).
    */
  def stepIndex(steps: Vector[EventMetadata], id: EventId, reference: Option[StateReference]): Int = {
    val byId = steps.indexWhere(_.eventId == id)
    if byId >= 0 then byId else steps.lastIndexWhere(event => reference.exists(event.reference.contains))
  }

  private def same(first: EventMetadata, second: EventMetadata): Boolean = first.reference.exists(second.reference.contains)

  /** Where the answer of `history` (the held events, the current answer among them) stands among `known`, the metadata
    * of every event known, held or not.
    */
  def of[F <: InteractionFormat](history: InteractionHistory[F], known: Iterable[EventMetadata], default: InteractionFormat.State[F]): AnswerNavigation[InteractionFormat.State[F]] = {
    val held = history.metadata
    val all = known.map(event => event.eventId -> event).toMap ++ held
    val ordered = all.values.filter(_.kind == EventKind.Answer).toVector.sortBy(EventMetadata.order)
    val values: Map[EventId, InteractionFormat.State[F]] = history.answerEvents.map(event => event.eventId -> event.newState).toMap
    val current = history.latestAnswer.fold(default)(_.value)
    val defaultReference = history.referenceOf(default)
    val kept = stepsAmong(ordered)
    val steps = kept.map(event => Step(event.eventId, event.timestamp, values.get(event.eventId)))

    def indexOf(id: EventId, reference: Option[StateReference]): Int = stepIndex(kept, id, reference)

    val atDefault = ordered.lastOption.forall(_.reference.contains(defaultReference))
    ordered.lastOption match {
      case Some(event) if event.restoredFrom.nonEmpty =>
        val from = event.restoredFrom.flatMap(_.eventId)
        AnswerNavigation(steps, from.fold(-1)(indexOf(_, event.reference)), current, atDefault, None)
      case Some(event) if event.importance == UpdateImportance.DEFAULT => AnswerNavigation(steps, -1, current, atDefault, None)
      case Some(event) if event.importance == UpdateImportance.TEMPORARY =>
        if kept.lastOption.exists(same(_, event)) then AnswerNavigation(steps, steps.size - 1, current, atDefault, None)
        else AnswerNavigation(steps, steps.size, current, atDefault, values.get(event.eventId))
      case Some(event) => AnswerNavigation(steps, indexOf(event.eventId, event.reference), current, atDefault, None)
      case None => AnswerNavigation(steps, -1, current, true, None)
    }
  }
}
