package it.evadid.workbook.history

import it.evadid.vm.state.GdpDeployedProgram

import it.evadid.core.util.io.JsonText
import it.evadid.workbook.abstractions.{GraderReference, InteractionFormat, StateReference}
import it.evadid.workbook.abstractions.grading.GradingRecord
import it.evadid.workbook.abstractions.scaffolding.ScaffoldingRecord
import it.evadid.workbook.abstractions.scaffolding.{ScaffoldingResult, ScaffoldingStatus}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRecord, AnnotationRequest, AnnotationState, AnnotationStatus}
import it.evadid.workbook.abstractions.grading.{GradedState, GradingResult, GradingStatus, WorkbookInteractionGrader}
import it.evadid.workbook.sync.{EventSyncStrategy, UpdateImportance}
import it.evadid.workbook.history.events.*
import it.evadid.workbook.interactions.programming.GdpDeployedData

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

  /** A generated annotation as its answer's: deployed feedback with what that version did not record, such as the main
    * method a run started at ([[GdpDeployedData.annotation]]).
    */
  private def annotationRecord(event: AnnotationGeneratedEvent[F]): AnnotationRecord[?] =
    deployedPrograms.get(event.record.state).fold(event.record)(answer => GdpDeployedData.annotation(event.record, answer.newState))

  /** Programs written by the version deployed for the GdP course, by their reference (their pseudo state's hash). */
  private lazy val deployedPrograms: Map[StateReference, AnswerEvent[F]] =
    answerEvents.filter(event => GdpDeployedProgram.isDeployed(event.newState)).map(event => stateOf(event) -> event).toMap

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
  lazy val gradingEvents: Set[GradingEvent[F]] = events.values.collect {
    case event: GradingEvent[F] => event
  }
  lazy val scaffoldingEvents: Set[ScaffoldingEvent[F]] = events.values.collect {
    case event: ScaffoldingEvent[F] => event
  }
  lazy val annotationEvents: Set[AnnotationEvent[F]] = events.values.collect {
    case event: AnnotationEvent[F] => event
  }
  // Annotations are only of the formats the history's format lists.
  annotationEvents.foreach(InteractionFormat.requireSupported(format, _))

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

  /** Completed gradings per answer and grader, merged; readers resolve them with [[gradingForState]]. */
  lazy val gradingRecords: Map[StateReference, Map[GraderReference, GradingRecord[InteractionFormat.Grading[F]]]] =
    gradingEvents.collect { case event: GradingCompletedEvent[F] => event.record.copy(state = answerOf(event.state)) }.groupBy(_.state).view
      .mapValues(_.groupBy(_.grader).view.mapValues(_.reduce(_.merge(_))).toMap).toMap
  /** Completed hints per answer, merged; readers resolve them with [[scaffoldingForState]]. */
  lazy val scaffoldingRecords: Map[StateReference, ScaffoldingRecord[InteractionFormat.Scaffolding[F]]] =
    scaffoldingEvents.collect { case event: ScaffoldingCompletedEvent[F] => event.record.copy(state = answerOf(event.state)) }.groupBy(_.state).view
      .mapValues(_.reduce(_.merge(_))).toMap
  /** Confirmation requires the latest answer and every feedback event for it. Stores that list by metadata apply the
    * same rule to metadata ([[it.evadid.workbook.sync.model.HistoryInformation.answer]]); here it reads contents, so
    * that only the latest answer is fingerprinted.
    */
  lazy val latestAnswerEvents: Set[InteractionEvent[F]] = {
    val answers = InteractionHistory.latest(cleanedHistory().answerEvents).toSet
    val states = answers.map(stateOf)
    answers.map(event => event: InteractionEvent[F]) ++
      (gradingEvents ++ scaffoldingEvents ++ annotationEvents).filter(event => states(stateOf(event)))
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

  def addGrading(result: GradingResult[InteractionFormat.State[F], InteractionFormat.Grading[F]]): InteractionHistory[F] = result.gradingStatus match {
    case GradingStatus.NotRequested | GradingStatus.NotFinished => this
    case _ =>
      val record = result.record(referenceOf(result.gradedState))
      if gradingEvents.exists {
        case event: GradingCompletedEvent[F] => event.record == record
        case _ => false
      } then this
      else addEvent(GradingCompletedEvent(record))
  }

  /** Records that `grader` started grading `state`. */
  def addGradingStart(state: InteractionFormat.State[F],
      grader: WorkbookInteractionGrader[InteractionFormat.State[F], InteractionFormat.Grading[F]], timestamp: Instant): InteractionHistory[F] =
    addEvent(GradingStartedEvent(referenceOf(state), timestamp, grader.reference))

  def addGrading(result: GradedState[InteractionFormat.State[F], InteractionFormat.Grading[F]]): InteractionHistory[F] =
    result.graderResultMap.values.foldLeft(this)(_.addGrading(_))

  def addGradings(results: Iterable[GradingResult[InteractionFormat.State[F], InteractionFormat.Grading[F]]]): InteractionHistory[F] =
    results.foldLeft(this)(_.addGrading(_))

  def addScaffolding(result: ScaffoldingResult[InteractionFormat.State[F], InteractionFormat.Scaffolding[F]]): InteractionHistory[F] = {
    val record = result.record(referenceOf(result.forState))
    result.scaffoldingStatus match {
      case _: ScaffoldingStatus.ScaffoldingRequestedButNotFinished if scaffoldingEvents.exists {
        case event: ScaffoldingStartedEvent[F] => event.state == record.state && event.timestamp == record.scaffoldingTime && event.scaffoldingEntity == record.scaffoldingEntity
        case _ => false
      } => this
      case _: ScaffoldingStatus.ScaffoldingRequestedButNotFinished =>
        addEvent(ScaffoldingStartedEvent(record.state, record.scaffoldingTime, record.scaffoldingEntity))
      case _ if scaffoldingEvents.exists {
        case event: ScaffoldingCompletedEvent[F] => event.record == record
        case _ => false
      } => this
      case _ => addEvent(ScaffoldingCompletedEvent(record))
    }
  }

  /** Records that an annotation of `format` was requested for `state`. */
  def addAnnotationRequest(state: InteractionFormat.State[F], format: AnnotationFormat[?, ?], timestamp: Instant): InteractionHistory[F] =
    addEvent(AnnotationRequestedEvent(referenceOf(state), timestamp, format))

  /** Records a generated annotation; an equal record is recorded once. */
  def addAnnotation(record: AnnotationRecord[?]): InteractionHistory[F] =
    if annotationEvents.exists {
      case event: AnnotationGeneratedEvent[F] => event.record == record
      case _ => false
    } then this
    else addEvent(AnnotationGeneratedEvent(record))

  def addScaffoldings(results: Iterable[ScaffoldingResult[InteractionFormat.State[F], InteractionFormat.Scaffolding[F]]]): InteractionHistory[F] =
    results.foldLeft(this)(_.addScaffolding(_))

  /** Removes superseded DEFAULT and TEMPORARY answers and upgraded ones with the feedback of only those answers; see
    * [[InteractionHistory.retained]]. Feedback of retained answers stays, except stopped and failed annotations that a
    * completed annotation of the same answer, format and request supersedes ([[AnnotationFormat.sameRequest]]: a run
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
    val obsolete = answerEvents.filterNot(answer => retainedIds(answer.eventId))
    val retained = answerEvents -- obsolete
    // Answers compare by value rather than by fingerprint, so that only the few obsolete ones are fingerprinted.
    val obsoleteAnswers = obsolete.filterNot(answer => retained.exists(_.newState == answer.newState)).map(stateOf)
    val generated = annotationEvents.toSeq.collect { case event: AnnotationGeneratedEvent[F] => (event, stateOf(event), annotationRecord(event)) }
    val completed = generated.collect { case (_, answer, record) if record.status == AnnotationStatus.Completed => (answer, record) }
      .groupMap((answer, record) => (answer, record.format))(_._2)
    val superseded = generated.collect { case (event, answer, record) if record.status != AnnotationStatus.Completed &&
      completed.getOrElse((answer, record.format), Nil).exists(InteractionHistory.sameRequest(_, record)) => event: InteractionEvent[F]
    }
    val removed = superseded.toSet
    val kept = if obsolete.isEmpty && removed.isEmpty then events else events.selecting {
      case answer: AnswerEvent[F] => !obsolete(answer)
      case feedback: FeedbackEvent[F] => !obsoleteAnswers(stateOf(feedback)) && !removed(feedback)
    }
    if kept eq events then this else copy(events = kept)
  }

  /** Project the latest lifecycle event per configured grader identity. Completion wins a timestamp tie. */
  def gradingForState(knownGraders: Seq[WorkbookInteractionGrader[InteractionFormat.State[F], InteractionFormat.Grading[F]]], state: InteractionFormat.State[F]): GradedState[InteractionFormat.State[F], InteractionFormat.Grading[F]] = {
    val answer = referenceOf(state)
    val relevant = gradingEvents.filter(stateOf(_) == answer).groupBy(_.grader)
    val results = knownGraders.distinctBy(_.key).map { grader =>
      val candidates = relevant.getOrElse(grader.reference, Set.empty)
      val latest = InteractionEvents.latestTies(candidates)
      val latestTime = latest.headOption.map(_.timestamp)
      val completed = candidates.collect { case event: GradingCompletedEvent[F] if latest.exists(_.isInstanceOf[GradingCompletedEvent[F]]) =>
        event.record.resolve(grader, state)
      }
      val result = completed.reduceOption(_.merge(_)).getOrElse(GradingResult(
        grader, state,
        if latest.nonEmpty then GradingStatus.NotFinished else GradingStatus.NotRequested,
        None, None, latestTime.getOrElse(Instant.MIN)))
      grader -> result
    }.toMap
    GradedState(state, results)
  }

  def scaffoldingForState(state: InteractionFormat.State[F]): Option[ScaffoldingResult[InteractionFormat.State[F], InteractionFormat.Scaffolding[F]]] = {
    val answer = referenceOf(state)
    val relevant = scaffoldingEvents.filter(stateOf(_) == answer)
    val latest = InteractionEvents.latestTies(relevant)
    if latest.exists(_.isInstanceOf[ScaffoldingCompletedEvent[F]]) then completedScaffolding(state)
    else latest.collectFirst { case event: ScaffoldingStartedEvent[F] =>
      ScaffoldingResult(state, ScaffoldingStatus.ScaffoldingRequestedButNotFinished(), event.scaffoldingEntity, None, event.timestamp)
    }
  }

  /** The latest generated annotation of `format` for `state`, of those that answer `request` where one is given
    * ([[AnnotationFormat.answers]]: formats whose requests run side by side record one per request, a unit-test run per
    * test); completion wins a timestamp tie (a coarse clock, as Scala.js's, can give a run the time of the run of
    * another main method stopped for it).
    */
  def completedAnnotation[A](format: AnnotationFormat[InteractionFormat.State[F], A], state: InteractionFormat.State[F],
      request: Option[AnnotationRequest] = None): Option[AnnotationRecord[A]] = {
    val answer = referenceOf(state)
    // The format determines the value's type.
    annotationEvents.collect { case event: AnnotationGeneratedEvent[F] if stateOf(event) == answer && event.format == format => annotationRecord(event) }
      .map(_.asInstanceOf[AnnotationRecord[A]]).filter(record => request.forall(format.answers(state, record.value, _)))
      .maxByOption(InteractionHistory.recency)
  }

  /** The latest annotation of `format` for `state`: generated, or only requested; a result wins a timestamp tie, a
    * completed one over others ([[completedAnnotation]]). Of a format whose requests run side by side, the latest one
    * generated for `request` ([[AnnotationFormat.answers]]).
    */
  def annotationForState[A](format: AnnotationFormat[InteractionFormat.State[F], A],
      state: InteractionFormat.State[F], request: AnnotationRequest = AnnotationRequest.OfAnswer): Option[AnnotationState[A]] = {
    val answer = referenceOf(state)
    // Requests that run side by side record one annotation each; a request names none, so only generated ones tell.
    val answering = annotationEvents.filter(event => stateOf(event) == answer && event.format == format).filter {
      case event: AnnotationGeneratedEvent[F] => !format.concurrentRequests ||
        format.answers(state, annotationRecord(event).value.asInstanceOf[A], request)
      case _ => !format.concurrentRequests
    }
    val latest = InteractionEvents.latestTies(answering)
    latest.collect { case event: AnnotationGeneratedEvent[F] => annotationRecord(event) }.maxByOption(InteractionHistory.recency) match {
      // The format determines the value's type.
      case Some(record) => Some(AnnotationState.Generated(record.status, record.value.asInstanceOf[A], record.time))
      case None => latest.headOption.map(event => AnnotationState.Requested(event.timestamp))
    }
  }

  /** The completed results for `state` of those `graders` that recorded one. */
  def completedGradings(graders: Seq[WorkbookInteractionGrader[InteractionFormat.State[F], InteractionFormat.Grading[F]]],
      state: InteractionFormat.State[F]): Seq[GradingResult[InteractionFormat.State[F], InteractionFormat.Grading[F]]] = {
    val recorded = gradingRecords.getOrElse(referenceOf(state), Map.empty)
    graders.distinctBy(_.key).flatMap(grader => recorded.get(grader.reference).map(_.resolve(grader, state)))
  }

  /** The completed hint for `state`, if one was recorded. */
  def completedScaffolding(state: InteractionFormat.State[F]): Option[ScaffoldingResult[InteractionFormat.State[F], InteractionFormat.Scaffolding[F]]] =
    scaffoldingRecords.get(referenceOf(state)).map(_.resolve(state))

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
  /** Whether `completed` and `other`, records of one answer and format, answer the same requests
    * ([[AnnotationFormat.sameRequest]]).
    */
  private def sameRequest[A](completed: AnnotationRecord[A], other: AnnotationRecord[?]): Boolean =
    // The format determines the value's type.
    completed.format.sameRequest(completed.value, other.value.asInstanceOf[A])

  /** Orders annotation records by time, a completed one after others of the same time. */
  private def recency(record: AnnotationRecord[?]): (Instant, Boolean) = (record.time, record.status == AnnotationStatus.Completed)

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
      gradings: Set[GradedState[InteractionFormat.State[F], InteractionFormat.Grading[F]]] = Set.empty[GradedState[InteractionFormat.State[F], InteractionFormat.Grading[F]]], scaffoldings: Set[ScaffoldingResult[InteractionFormat.State[F], InteractionFormat.Scaffolding[F]]] = Set.empty[ScaffoldingResult[InteractionFormat.State[F], InteractionFormat.Scaffolding[F]]]): InteractionHistory[F] =
    empty(format).addStates(states).addGradings(gradings.flatMap(_.graderResultMap.values)).addScaffoldings(scaffoldings)

  // no backward compatible version!
}
