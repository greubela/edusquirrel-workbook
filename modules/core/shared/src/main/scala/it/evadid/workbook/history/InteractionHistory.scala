package it.evadid.workbook.history

import it.evadid.core.util.io.JsonText
import it.evadid.workbook.abstractions.{GraderReference, InteractionFormat, ScaffolderReference, StateReference}
import it.evadid.workbook.abstractions.scaffolding.{Hint, HintRequest}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest}
import it.evadid.workbook.abstractions.feedback.{FeedbackRecord, FeedbackSelection, FeedbackSource, FeedbackState}
import it.evadid.workbook.abstractions.grading.{Assessment, GradedState, GradingResult, WorkbookInteractionGrader}
import it.evadid.workbook.sync.{EventSyncStrategy, UpdateImportance}
import it.evadid.workbook.history.events.*

import java.time.Instant
import upickle.default.*
import scala.util.Try

/** Canonical interaction history: all saved state and feedback live in timestamped events. The format derives the
  * references feedback events use for answers.
  */
case class InteractionHistory[F <: InteractionFormat](
    format: F,
    events: InteractionEvents[F]
) {
  type Format = F
  type InteractionStateType = InteractionFormat.State[F]
  type GradingInfoType = InteractionFormat.Grading[F]
  type ScaffoldingInfoType = InteractionFormat.Scaffolding[F]

  /** The reference feedback uses for `state`. */
  def referenceOf(state: InteractionFormat.State[F]): StateReference = InteractionFormat.referenceOf(format, state)

  /** Answers written by the version deployed for the GdP course, by the reference its feedback uses for them. */
  private lazy val gdpDeployedAnswers: Map[StateReference, AnswerEvent[F]] =
    answerEvents.flatMap { case event: AnswerChangedEvent[F] => event.gdpDeployedReference.map(_ -> event); case _ => None }.toMap

  /** The answer `reference` names: a deployed answer's current reference, else itself. */
  private def answerOf(reference: StateReference): StateReference = gdpDeployedAnswers.get(reference).fold(reference)(stateOf)

  /** The answer an event belongs to: an answer event's own, or the one a feedback event refers to. Only the answers
    * asked for are fingerprinted, never all of them: histories are derived anew on every change.
    */
  def stateOf(event: InteractionEvent[F]): StateReference = event match {
    case answer: AnswerEvent[F] => referenceOf(answer.newState)
    case feedback: FeedbackEvent[F] => answerOf(feedback.state)
  }

  /** The metadata of every held event, with the answer it belongs to ([[EventMetadata.of]]). */
  lazy val metadata: Map[EventId, EventMetadata] = events.values.map(event => event.eventId -> EventMetadata.of(event, stateOf(event))).toMap

  /** The events that set the answer: changes and restorations. */
  lazy val answerEvents: Set[AnswerEvent[F]] = events.values.collect {
    case event: AnswerEvent[F] => event
  }
  /** Requests and ends of feedback named by its source. */
  lazy val sourcedEvents: Set[SourcedFeedbackEvent[F]] = events.values.collect {
    case event: SourcedFeedbackEvent[F] => event
  }
  /** Requests and ends of the graders' assessments. */
  lazy val gradingEvents: Set[SourcedFeedbackEvent[F]] = sourcedEvents.filter(_.source.isInstanceOf[FeedbackSource.Grading[?]])
  // Annotations are only of the formats the history's format lists.
  sourcedEvents.foreach(InteractionFormat.requireSupported(format, _))
  /** The ended feedback, each record with the answer its event belongs to. */
  private lazy val endedRecords: Seq[(FeedbackEndedEvent[F], FeedbackRecord[?])] =
    sourcedEvents.toSeq.collect { case event: FeedbackEndedEvent[F] => event -> event.record.copy(state = stateOf(event)) }

  /** The recorded answers with their importance and time. */
  lazy val answerStates: Set[InteractionState[InteractionFormat.State[F]]] =
    answerEvents.map(event => InteractionState(event.newState, event.updateImportance, event.timestamp))
  /** The latest recorded answer ([[InteractionHistory.latest]]): the latest one the learner gave, else the default.
    * Like everything a history derives, it is derived once: views ask for it again on every change of any answer.
    */
  lazy val latestAnswer: Option[InteractionState[InteractionFormat.State[F]]] =
    InteractionHistory.latest(answerEvents).map(event => InteractionState(event.newState, event.updateImportance, event.timestamp))

  /** The latest answer the learner gave ([[InteractionHistory.isGiven]]); what the page, reviews and submission summaries
    * report ([[it.evadid.workbook.reports.InteractionReport]]).
    */
  def latestGiven: Option[InteractionState[InteractionFormat.State[F]]] =
    latestAnswer.filter(answer => InteractionHistory.isGiven(answer.updateImportance))

  /** The recorded assessments per answer and grader, each the one that stands for it ([[FeedbackRecord.preferred]]). */
  lazy val gradingRecords: Map[StateReference, Map[GraderReference, FeedbackRecord[Assessment[InteractionFormat.Grading[F]]]]] =
    endedRecords.flatMap((_, record) => record.source match {
      case grading: FeedbackSource.Grading[?] => record.as(InteractionFormat.gradingSource(format, grading.grader)).map(grading.grader -> _)
      case _ => None
    }).groupBy(_._2.state).view.mapValues(_.groupBy(_._1).view.mapValues(records => FeedbackRecord.preferred(records.map(_._2)).get).toMap).toMap

  /** Confirmation requires the latest answer and every feedback event for it. Stores that list by metadata apply the
    * same rule to metadata ([[it.evadid.workbook.sync.model.HistoryInformation.answer]]); here it reads contents, so
    * that only the latest answer is fingerprinted.
    */
  lazy val latestAnswerEvents: Set[InteractionEvent[F]] = {
    val answers = InteractionHistory.latest(cleanedHistory().answerEvents).toSet
    val states = answers.map(stateOf)
    answers.map(event => event: InteractionEvent[F]) ++
      sourcedEvents.filter(event => states(stateOf(event)))
  }

  /** Whether the learner answered ([[latestGiven]]). */
  def interacted: Boolean = latestGiven.nonEmpty

  def timestampLastChanged: Option[Instant] = events.timestampLastChanged

  def size: Int = events.values.size

  def addEvent(event: InteractionEvent[F]): InteractionHistory[F] =
    copy(events = events.updated(event))

  def addState(state: InteractionState[InteractionFormat.State[F]]): InteractionHistory[F] =
    if answerEvents.exists(event => event.newState == state.value && event.timestamp == state.timestamp && event.updateImportance == state.updateImportance) then this
    else addEvent(AnswerChangedEvent(state.value, state.timestamp, state.updateImportance))

  def addStates(states: Iterable[InteractionState[InteractionFormat.State[F]]]): InteractionHistory[F] =
    states.foldLeft(this)(_.addState(_))

  /** Records an ended `result`; one without an outcome records nothing. */
  def addGrading(result: GradingResult[InteractionFormat.State[F], InteractionFormat.Grading[F]]): InteractionHistory[F] = result.state match {
    case FeedbackState.Ended(outcome, at) =>
      addFeedback(FeedbackRecord(InteractionFormat.gradingSource(format, result.grader.reference), referenceOf(result.gradedState), outcome, at))
    case _ => this
  }

  def addGrading(result: GradedState[InteractionFormat.State[F], InteractionFormat.Grading[F]]): InteractionHistory[F] =
    result.graderResultMap.values.foldLeft(this)(_.addGrading(_))

  def addGradings(results: Iterable[GradingResult[InteractionFormat.State[F], InteractionFormat.Grading[F]]]): InteractionHistory[F] =
    results.foldLeft(this)(_.addGrading(_))

  /** Records that feedback from `source` was requested for `state`. */
  def addFeedbackRequest(source: FeedbackSource[?], state: InteractionFormat.State[F], timestamp: Instant): InteractionHistory[F] =
    addEvent(FeedbackRequestedEvent(source, referenceOf(state), timestamp))

  /** Records ended feedback; an equal record is recorded once. */
  def addFeedback(record: FeedbackRecord[?]): InteractionHistory[F] =
    if sourcedEvents.exists {
      case event: FeedbackEndedEvent[F] => event.record == record
      case _ => false
    } then this
    else addEvent(FeedbackEndedEvent(record))

  /** Removes superseded DEFAULT and TEMPORARY answers and upgraded ones with the feedback of only those answers; see
    * [[InteractionHistory.retained]]. Feedback of retained answers stays, except stopped and failed feedback that
    * completed feedback of the same answer, source and request supersedes ([[FeedbackSource.sameRequest]]: a run
    * of the same main method): the completed one is that request's result, whatever their times (a coarse clock, as
    * Scala.js's, can give them the same time). Derived once per history; a clean history is its own cleanup, so that
    * what it derived stays.
    */
  def cleanedHistory(): InteractionHistory[F] = cleaned

  /** [[cleanedHistory]] among the events `others` names by their metadata, which are known but not held (released by
    * the holding rule or only reported by a destination): the answers are ordered and compared among all of them, so
    * that an answer is never taken for upgraded by one that only follows it among the held ones. Also names the
    * answers among `others` that the cleanup drops.
    */
  def cleanedAmong(others: Iterable[EventMetadata]): (InteractionHistory[F], Set[EventId]) = {
    val unheld = others.filter(other => other.kind == EventKind.Answer && !events.ids(other.eventId))
    if unheld.isEmpty then (cleaned, Set.empty) else {
      val retainedIds = retainedAmong(unheld)
      (cleanedKeeping(retainedIds), unheld.map(_.eventId).toSet -- retainedIds)
    }
  }

  private def retainedAmong(unheld: Iterable[EventMetadata]): Set[EventId] =
    InteractionHistory.retained(answerEvents.toSeq.map(InteractionHistory.Held(_)) ++ unheld.map(InteractionHistory.Unheld[F](_)),
      (held: AnswerEvent[F]) => stateOf(held)).map(_.eventId)

  private lazy val cleaned: InteractionHistory[F] = cleanedKeeping(retainedAmong(Nil))

  private def cleanedKeeping(retainedIds: Set[EventId]): InteractionHistory[F] = {
    // An answer a hint names stays: hints belong to the task and keep the answer they were written for.
    val hinted = endedRecords.collect { case (_, record) if record.source.isInstanceOf[FeedbackSource.Hint[?]] => record.state }.toSet
    val obsolete = answerEvents.filterNot(answer => retainedIds(answer.eventId)).filterNot(answer => hinted.nonEmpty && hinted(stateOf(answer)))
    val retained = answerEvents -- obsolete
    // Answers compare by value rather than by fingerprint, so that only the few obsolete ones are fingerprinted.
    val obsoleteAnswers = obsolete.filterNot(answer => retained.exists(_.newState == answer.newState)).map(stateOf)
    val completed = endedRecords.collect { case (_, record) if record.outcome.completed => record }.groupBy(record => (record.state, record.source))
    val superseded = endedRecords.collect { case (event, record) if !record.outcome.completed &&
      completed.getOrElse((record.state, record.source), Nil).exists(InteractionHistory.sameRequest(_, record)) => event: InteractionEvent[F]
    }
    val removed = superseded.toSet
    val kept = if obsolete.isEmpty && removed.isEmpty then events else events.selecting {
      case answer: AnswerEvent[F] => !obsolete(answer)
      case feedback: FeedbackEvent[F] => !obsoleteAnswers(stateOf(feedback)) && !removed(feedback)
    }
    if kept eq events then this else copy(events = kept)
  }

  /** The latest assessment of `state` of each of `knownGraders` ([[feedbackState]]), resolved against the grader. */
  def gradingForState(knownGraders: Seq[WorkbookInteractionGrader[InteractionFormat.State[F], InteractionFormat.Grading[F]]], state: InteractionFormat.State[F]): GradedState[InteractionFormat.State[F], InteractionFormat.Grading[F]] =
    GradedState(state, knownGraders.distinctBy(_.key).map(grader =>
      grader -> GradingResult(grader, state, feedbackState(FeedbackSelection.of(InteractionFormat.gradingSource(format, grader.reference)), state))).toMap)

  /** The feedback of `state` that stands for it ([[FeedbackRecord.preferred]]), of the records `selection` takes and,
    * where `answers` is given, of those whose value answers the request (a record without a value answers every one).
    * The one projection of recorded feedback; each kind names only its selection.
    */
  def recordedFeedback[V](selection: FeedbackSelection[V], state: InteractionFormat.State[F],
      answers: Option[V => Boolean] = None): Option[FeedbackRecord[V]] = {
    val answer = referenceOf(state)
    FeedbackRecord.preferred(endedRecords.flatMap((_, record) => Option.when(record.state == answer)(record).flatMap(selection.typed))
      .filter(record => answers.forall(asked => record.outcome.arrived.forall(asked))))
  }

  /** The latest feedback of `state` that `selection` takes: ended, or only requested; an ended one wins a timestamp tie,
    * a completed one over others ([[FeedbackRecord.preferred]]). With `answers` (feedback whose requests run side by
    * side), only ended records whose value answers the request count, since a request event names none; requests count
    * too where `withRequests`: then the feedback is pending while the latest event is a request, which any ended record
    * after it ends (a hint on the answer is pending while any hint request of it is, until a reply arrives).
    */
  def feedbackState[V](selection: FeedbackSelection[V], state: InteractionFormat.State[F],
      answers: Option[V => Boolean] = None, withRequests: Boolean = false): FeedbackState[V] = {
    val answer = referenceOf(state)
    val events = sourcedEvents.filter(event => selection.matches(event.source) && stateOf(event) == answer)
    // A request ends with an ended record at or after it of any request, also one `answers` leaves out (a question's reply).
    val asked = Some(InteractionEvents.latestTies(events).toSeq).filterNot(_.exists(_.isInstanceOf[FeedbackEndedEvent[?]])).flatMap(_.headOption)
    val counted = events.filter {
      case event: FeedbackEndedEvent[F] => answers.forall(arrived => selection.typed(event.record).flatMap(_.outcome.arrived).forall(arrived))
      case _ => answers.isEmpty
    }
    val latest = InteractionEvents.latestTies(counted)
    asked.filter(_ => withRequests && answers.nonEmpty) match {
      case Some(request) => FeedbackState.Requested(request.timestamp)
      case None => FeedbackRecord.preferred(latest.toSeq.collect { case event: FeedbackEndedEvent[F] => event.record }.flatMap(selection.typed)) match {
        case Some(record) => FeedbackState.Ended(record.outcome, record.time)
        case None => latest.headOption.fold(FeedbackState.NotRequested)(event => FeedbackState.Requested(event.timestamp))
      }
    }
  }

  /** Hints of this history's format, of every scaffolder: their source reads the format's hint data
    * ([[InteractionFormat.hintSource]]).
    */
  def hints: FeedbackSelection[Hint[InteractionFormat.Scaffolding[F]]] = FeedbackSelection(
    _.isInstanceOf[FeedbackSource.Hint[?]],
    record => record.source match {
      case hint: FeedbackSource.Hint[?] => record.as(InteractionFormat.hintSource(format, hint.scaffolder))
      case _ => None
    })

  /** The hints of the scaffolder `scaffolder` refers to. */
  def hintsOf(scaffolder: ScaffolderReference): FeedbackSelection[Hint[InteractionFormat.Scaffolding[F]]] =
    FeedbackSelection.of(InteractionFormat.hintSource(format, scaffolder))

  /** The hint of `scaffolder` on `state` that stands for it ([[HintRequest.OfAnswer]]), if one ended
    * ([[recordedFeedback]]).
    */
  def recordedHint(scaffolder: ScaffolderReference, state: InteractionFormat.State[F]): Option[FeedbackRecord[Hint[InteractionFormat.Scaffolding[F]]]] =
    recordedFeedback(hintsOf(scaffolder), state, Some(InteractionHistory.onAnswer))

  /** The latest hint of `scaffolder` on `state` ([[HintRequest.OfAnswer]], [[feedbackState]]); pending while any of its
    * hint requests of `state` is, since a request event names no request.
    */
  def hintForState(scaffolder: ScaffolderReference, state: InteractionFormat.State[F]): FeedbackState[Hint[InteractionFormat.Scaffolding[F]]] =
    feedbackState(hintsOf(scaffolder), state, Some(InteractionHistory.onAnswer), withRequests = true)

  /** The task's ended hints, oldest first: hints belong to the task, each record naming the answer that was current when
    * it was written. Hints of every scaffolder ([[FeedbackSource.Hint.scaffolder]]), on an answer and answers to
    * questions alike ([[HintRequest]]).
    */
  def taskHints: Seq[FeedbackRecord[Hint[InteractionFormat.Scaffolding[F]]]] =
    endedRecords.flatMap((_, record) => hints.typed(record)).toSeq.sortBy(_.time)

  /** The task's ended hints of `scaffolder`, oldest first ([[taskHints]]). */
  def taskHintsOf(scaffolder: ScaffolderReference): Seq[FeedbackRecord[Hint[InteractionFormat.Scaffolding[F]]]] =
    endedRecords.flatMap((_, record) => hintsOf(scaffolder).typed(record)).toSeq.sortBy(_.time)

  /** The recorded annotation of `format` for `state` ([[recordedFeedback]]), of those that answer `request` where one is
    * given ([[AnnotationFormat.answers]]: formats whose requests run side by side record one per request, a unit-test run
    * per test).
    */
  def recordedAnnotation[A](format: AnnotationFormat[InteractionFormat.State[F], A], state: InteractionFormat.State[F],
      request: Option[AnnotationRequest] = None): Option[FeedbackRecord[A]] =
    recordedFeedback(FeedbackSelection.of(FeedbackSource.Annotation(format)), state, request.map(asked => format.answers(state, _, asked)))

  /** The latest annotation of `format` for `state` ([[feedbackState]]); of a format whose requests run side by side, the
    * latest one ended for `request` ([[AnnotationFormat.answers]]).
    */
  def annotationForState[A](format: AnnotationFormat[InteractionFormat.State[F], A],
      state: InteractionFormat.State[F], request: AnnotationRequest = AnnotationRequest.OfAnswer): FeedbackState[A] =
    feedbackState(FeedbackSelection.of(FeedbackSource.Annotation(format)), state,
      Option.when(format.concurrentRequests)(format.answers(state, _, request)))

  /** The latest completed annotation of `format` of any answer ([[FeedbackRecord.latestCompleted]]), of those whose value
    * answers the request where `answers` is given: what a view keeps showing while the current answer has none
    * ([[it.evadid.workbook.control.FeedbackControl.latestAnnotation]]).
    */
  def latestCompleted[A](format: AnnotationFormat[InteractionFormat.State[F], A], answers: Option[A => Boolean] = None): Option[FeedbackRecord[A]] =
    FeedbackRecord.latestCompleted(endedRecords.flatMap((_, record) => record.as(FeedbackSource.Annotation(format)))
      .filter(record => answers.forall(asked => record.outcome.arrived.forall(asked))))

  /** The grading of `state` by `grader` that stands for it, if one ended ([[recordedFeedback]]). */
  def recordedGrading(grader: WorkbookInteractionGrader[InteractionFormat.State[F], InteractionFormat.Grading[F]],
      state: InteractionFormat.State[F]): Option[FeedbackRecord[Assessment[InteractionFormat.Grading[F]]]] =
    recordedFeedback(FeedbackSelection.of(InteractionFormat.gradingSource(format, grader.reference)), state)

  /** The ended gradings of `state` (assessments, and failures where a grader gave none) of those `graders` that
    * recorded one ([[recordedGrading]]).
    */
  def recordedGradings(graders: Seq[WorkbookInteractionGrader[InteractionFormat.State[F], InteractionFormat.Grading[F]]],
      state: InteractionFormat.State[F]): Seq[GradingResult[InteractionFormat.State[F], InteractionFormat.Grading[F]]] =
    graders.distinctBy(_.key).flatMap(grader => recordedGrading(grader, state).map(record =>
      GradingResult(grader, state, FeedbackState.Ended(record.outcome, record.time))))

  /** This history with the events of `other`; itself where it holds them all, so that what it derived stays. */
  def mergeWith(other: InteractionHistory[F]): InteractionHistory[F] = {
    val merged = events.values ++ other.events.values
    if merged.size == events.values.size then this else copy(events = InteractionEvents(merged))
  }

  def mergeWith(others: Seq[InteractionHistory[F]]): InteractionHistory[F] =
    others.foldLeft(this)(_.mergeWith(_))

  def cleanWithStrategy(syncStrategy: EventSyncStrategy): InteractionHistory[F] =
    copy(events = events.selecting(syncStrategy.selectEvents(events.values, stateOf)))
}

object InteractionHistory {
  /** Whether a hint answers the request for a hint on the answer. */
  private def onAnswer(hint: Hint[?]): Boolean = hint.request == HintRequest.OfAnswer

  /** Whether `completed` and `other`, records of one answer and source, answer the same request
    * ([[FeedbackSource.sameRequest]]); a record without a value answers every one.
    */
  private def sameRequest[V](completed: FeedbackRecord[V], other: FeedbackRecord[?]): Boolean =
    other.as(completed.source).forall(typed => completed.outcome.arrived.zip(typed.outcome.arrived)
      .forall((first, second) => completed.source.sameRequest(first, second)))

  /** An answer a cleanup weighs: held with its content, or known by its metadata alone. */
  private sealed trait Weighed[F <: InteractionFormat] {
    def eventId: EventId

    def importance: UpdateImportance

    def order: (Instant, Int, String)
  }

  private final case class Held[F <: InteractionFormat](event: AnswerEvent[F]) extends Weighed[F] {
    def eventId: EventId = event.eventId

    def importance: UpdateImportance = event.updateImportance

    def order: (Instant, Int, String) = EventMetadata.order(event)
  }

  private final case class Unheld[F <: InteractionFormat](metadata: EventMetadata) extends Weighed[F] {
    def eventId: EventId = metadata.eventId

    def importance: UpdateImportance = metadata.importance

    def order: (Instant, Int, String) = EventMetadata.order(metadata)
  }

  /** The answers a cleanup keeps: DEFAULT answers only while no other answer exists, TEMPORARY answers only while
    * they are the latest ([[order]]), and no answer that the next one upgrades (the same answer with a higher
    * importance, e.g. MINOR committed as MAJOR, also at the same time). The latest answer always remains. Held answers
    * compare by value; an answer known by its metadata alone compares by reference (`referenceOf` a held one), and one
    * without a reference is the same as no other.
    */
  private def retained[F <: InteractionFormat](answers: Seq[Weighed[F]], referenceOf: AnswerEvent[F] => StateReference): Set[Weighed[F]] = {
    val givenAnswers = answers.filter(answer => isGiven(answer.importance))
    val candidates = if givenAnswers.nonEmpty then givenAnswers else answers.maxByOption(_.order).toSeq
    val last = candidates.maxByOption(_.order)
    val kept = candidates.filter(answer => answer.importance != UpdateImportance.TEMPORARY || last.contains(answer))
    val ordered = kept.sortBy(_.order)

    def reference(answer: Weighed[F]): Option[StateReference] = answer match {
      case Held(event) => Some(referenceOf(event))
      case Unheld(metadata) => metadata.reference
    }

    def same(earlier: Weighed[F], later: Weighed[F]): Boolean = (earlier, later) match {
      case (Held(first), Held(second)) => first.newState == second.newState
      case _ => reference(earlier).exists(reference(later).contains)
    }

    val upgraded = ordered.zip(ordered.drop(1)).collect {
      case (earlier, later) if later.importance.ordinal > earlier.importance.ordinal && same(earlier, later) => earlier
    }.toSet
    kept.toSet -- upgraded
  }

  given [F <: InteractionFormat](using format: ValueOf[F]): ReadWriter[InteractionHistory[F]] =
    InteractionFormat.codecsFor(format.value).historyReadWriter

  /** Answers in time order ([[EventMetadata.order]]). */
  def order(answer: AnswerEvent[?]): (Instant, Int, String) = EventMetadata.order(answer)

  /** Whether an answer of `importance` was given by the learner: DEFAULT answers are the exercise's. The one place that
    * decides it.
    */
  def isGiven(importance: UpdateImportance): Boolean = importance != UpdateImportance.DEFAULT

  /** The answers that count for the latest one: those the learner gave ([[isGiven]]); the default only while none is. */
  def counted[E <: AnswerEvent[?]](answers: Set[E]): Set[E] = countedBy(answers)(_.updateImportance)

  private def countedBy[E](answers: Set[E])(importance: E => UpdateImportance): Set[E] = {
    val givenAnswers = answers.filter(answer => isGiven(importance(answer)))
    if givenAnswers.nonEmpty then givenAnswers else answers
  }

  /** The latest of the [[counted]] `answers` by [[order]]: the one place that decides which answer is the latest. */
  def latest[E <: AnswerEvent[?]](answers: Iterable[E]): Option[E] =
    countedBy(answers.toSet)(_.updateImportance).maxByOption(EventMetadata.order)

  /** [[latest]] for answers known by their `metadata` alone, such as answers not yet decoded or not held. */
  def latestBy[E](answers: Iterable[E])(metadata: E => EventMetadata): Option[E] =
    countedBy(answers.toSet)(answer => metadata(answer).importance).maxByOption(answer => EventMetadata.order(metadata(answer)))

  /** The answer JSON of the latest answer, by [[order]], in a history's JSON that its format cannot read (such as data
    * of a withdrawn schema): answers are left as written, so reviewers still see what was answered
    * (`it.evadid.workbook.review.AnswerText.saved`). The only reading of answers outside the format's codec.
    */
  def latestWrittenAnswer(history: ujson.Value): Option[ujson.Value] = {
    import it.evadid.core.util.io.serializer.DefaultSerializer.instantReadWriter
    Try(history("events")("values").arr.toSeq.filter(_.obj.contains("newState")).maxByOption(event =>
        EventMetadata.order(JsonText.read[Instant](event("timestamp")), JsonText.read[UpdateImportance](event("updateImportance")), event("eventId").str))
      .map(_("newState"))).toOption.flatten
  }

  def empty[F <: InteractionFormat](format: F): InteractionHistory[F] = InteractionHistory[F](format, InteractionEvents.empty)

  /** Build events from typed answers and completed results; this does not decode an older saved schema. */
  def fromResults[F <: InteractionFormat](format: F, states: Set[InteractionState[InteractionFormat.State[F]]],
      gradings: Set[GradedState[InteractionFormat.State[F], InteractionFormat.Grading[F]]] = Set.empty[GradedState[InteractionFormat.State[F], InteractionFormat.Grading[F]]]): InteractionHistory[F] =
    empty(format).addStates(states).addGradings(gradings.flatMap(_.graderResultMap.values))

  // no backward compatible version!
}
