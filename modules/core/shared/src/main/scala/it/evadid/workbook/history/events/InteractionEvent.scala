package it.evadid.workbook.history.events

import it.evadid.core.util.io.serializer.DefaultSerializer.given
import it.evadid.workbook.abstractions.{FeedbackEntity, GraderReference, InteractionFormat, StateReference}
import it.evadid.workbook.abstractions.grading.{GradingRecord, GradingStatus}
import it.evadid.workbook.abstractions.scaffolding.{ScaffoldingRecord, ScaffoldingStatus}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRecord}
import it.evadid.workbook.sync.UpdateImportance

import java.time.Instant
import upickle.default.*
import upickle.implicits.key

/** Events are immutable: an [[EventId]] names exactly one content, and a revision is a new event. Saved events
  * are tagged with their fixed `@key` names, so the classes can be renamed. Only answer events hold an answer;
  * feedback events refer to it by [[StateReference]] and to graders by [[GraderReference]].
  */
sealed trait InteractionEvent[F <: InteractionFormat] {
  def eventId: EventId
  def timestamp: Instant
  def updateImportance: UpdateImportance

  /** The ID's hash: equal events share their ID, and the hash need not read the answer, which a history's sets and
    * maps would otherwise hash in full on every change (a long text or program per event). Equality stays structural.
    */
  override final def hashCode: Int = eventId.hashCode
}

/** Grading, scaffolding and annotation events, which refer to their answer. */
sealed trait FeedbackEvent[F <: InteractionFormat] extends InteractionEvent[F] {
  def state: StateReference
}

/** An event that sets the answer: a change ([[AnswerChangedEvent]]) or a return to an earlier answer
  * ([[AnswerRestoredEvent]]). Both hold the answer they set, so feedback finds it by its reference alone.
  */
sealed trait AnswerEvent[F <: InteractionFormat] extends InteractionEvent[F] {
  def newState: InteractionFormat.State[F]
}

/** `gdpDeployedReference` is set only for an answer written by the version deployed for the GdP course
  * ([[it.evadid.workbook.interactions.programming.state.GdpDeployedData]]): the reference that version's feedback uses for
  * it, which the history resolves to the converted answer ([[it.evadid.workbook.history.InteractionHistory.stateOf]]).
  */
@key("AnswerChangedEvent")
case class AnswerChangedEvent[F <: InteractionFormat](
    newState: InteractionFormat.State[F],
    timestamp: Instant,
    updateImportance: UpdateImportance,
    eventId: EventId = EventId.random(),
    gdpDeployedReference: Option[StateReference] = None
) extends AnswerEvent[F]

/** A return to an earlier answer (the history navigation's back, forward and latest) or, with `restoredFrom` empty, to
  * the exercise's default (a reset). It holds the restored answer itself, so it never depends on the event it names
  * still being loaded or kept; the answer's feedback is found by its reference and is not computed again. Restorations
  * are not steps of the navigation ([[it.evadid.workbook.history.AnswerNavigation]]).
  */
@key("AnswerRestoredEvent")
case class AnswerRestoredEvent[F <: InteractionFormat](
    newState: InteractionFormat.State[F],
    restoredFrom: Option[EventId],
    timestamp: Instant,
    updateImportance: UpdateImportance,
    eventId: EventId = EventId.random()
) extends AnswerEvent[F]

sealed trait GradingEvent[F <: InteractionFormat] extends FeedbackEvent[F] {
  def grader: GraderReference
}

/** Requests are kept like results: a history shows what was asked for, even when no result arrived. */
@key("GradingStartedEvent")
case class GradingStartedEvent[F <: InteractionFormat](
    state: StateReference,
    timestamp: Instant,
    grader: GraderReference,
    updateImportance: UpdateImportance = UpdateImportance.MAJOR,
    eventId: EventId = EventId.random()
) extends GradingEvent[F]

/** The record is the single source of truth for the answer, grader and completion time. */
@key("GradingCompletedEvent")
case class GradingCompletedEvent[F <: InteractionFormat](
    record: GradingRecord[InteractionFormat.Grading[F]],
    updateImportance: UpdateImportance = UpdateImportance.MAJOR,
    eventId: EventId = EventId.random()
) extends GradingEvent[F] {
  require(record.gradingStatus != GradingStatus.NotRequested && record.gradingStatus != GradingStatus.NotFinished,
    "A completed grading event requires a completed assessment or execution error")
  override def state: StateReference = record.state
  override def timestamp: Instant = record.gradingTime
  override def grader: GraderReference = record.grader
}

sealed trait ScaffoldingEvent[F <: InteractionFormat] extends FeedbackEvent[F] {
  def scaffoldingEntity: FeedbackEntity
}

@key("ScaffoldingStartedEvent")
case class ScaffoldingStartedEvent[F <: InteractionFormat](
    state: StateReference,
    timestamp: Instant,
    scaffoldingEntity: FeedbackEntity,
    updateImportance: UpdateImportance = UpdateImportance.MAJOR,
    eventId: EventId = EventId.random()
) extends ScaffoldingEvent[F]

@key("ScaffoldingCompletedEvent")
case class ScaffoldingCompletedEvent[F <: InteractionFormat](
    record: ScaffoldingRecord[InteractionFormat.Scaffolding[F]],
    updateImportance: UpdateImportance = UpdateImportance.MAJOR,
    eventId: EventId = EventId.random()
) extends ScaffoldingEvent[F] {
  require(record.scaffoldingStatus != ScaffoldingStatus.ScaffoldingRequestedButNotFinished(),
    "A completed scaffolding event requires feedback or an execution error")
  override def state: StateReference = record.state
  override def timestamp: Instant = record.scaffoldingTime
  override def scaffoldingEntity: FeedbackEntity = record.scaffoldingEntity
}

/** Annotation events; one format names the annotation of an answer. Partial results are never events. */
sealed trait AnnotationEvent[F <: InteractionFormat] extends FeedbackEvent[F] {
  def format: AnnotationFormat[?, ?]
}

@key("AnnotationRequestedEvent")
case class AnnotationRequestedEvent[F <: InteractionFormat](
    state: StateReference,
    timestamp: Instant,
    format: AnnotationFormat[?, ?],
    updateImportance: UpdateImportance = UpdateImportance.MAJOR,
    eventId: EventId = EventId.random()
) extends AnnotationEvent[F]

/** The record is the single source of truth for the answer, format, outcome and time. */
@key("AnnotationGeneratedEvent")
case class AnnotationGeneratedEvent[F <: InteractionFormat](
    record: AnnotationRecord[?],
    updateImportance: UpdateImportance = UpdateImportance.MAJOR,
    eventId: EventId = EventId.random()
) extends AnnotationEvent[F] {
  override def state: StateReference = record.state
  override def timestamp: Instant = record.time
  override def format: AnnotationFormat[?, ?] = record.format
}
