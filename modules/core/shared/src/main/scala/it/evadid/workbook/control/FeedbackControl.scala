package it.evadid.workbook.control


import it.evadid.core.datastructures.state.State
import it.evadid.core.datastructures.storage.{AsyncCacheFunctionWithContext, EvaDataCacheWithContext}
import it.evadid.core.util.logging.derived.ConsoleLogger
import it.evadid.core.util.error.SerializedException
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.grading.{GradedState, GradingEvidence, GradingResult, GradingStatus, WorkbookInteractionGrader}
import it.evadid.workbook.abstractions.scaffolding.{Hint as HintValue, ScaffoldingEvidence}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationReader, AnnotationRequest, AnnotationRun, WorkbookInteractionAnnotator}
import it.evadid.workbook.abstractions.feedback.{FeedbackFailure, FeedbackOutcome, FeedbackRecord, FeedbackSource, FeedbackState}
import it.evadid.core.util.error.FailureCause
import it.evadid.core.datastructures.state.observable.ObservableValue
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.history.InteractionHistory

import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.core.util.logging.Logger
import it.evadid.workbook.model.InteractionEntry

import java.time.Instant
import scala.concurrent.{ExecutionContext, Future, Promise}
import java.util.concurrent.CancellationException
import scala.util.{Failure, Success, Try}

/** How feedback reads and records the history of its interaction in one session. */
trait FeedbackTarget[F <: InteractionFormat] {
  def interaction: WorkbookInteractionElement[F]

  def currentHistory: InteractionHistory[F]

  /** Loads every content of the history, of which [[currentHistory]] may hold only part
    * ([[it.evadid.workbook.history.HistoryHolding]]).
    */
  def loadAll(): Future[Unit]

  def execution: ExecutionContextInformation

  /** Where failures of feedback that nobody waits for (automatic runs, malformed results) are reported. */
  def logger: Logger

  /** False once the session has been replaced: requests then fail and results are dropped. */
  def isCurrent: Boolean

  def publish(transition: InteractionHistory[F] => InteractionHistory[F]): Unit
}

/** Grading, scaffolding and annotations of one interaction in one session.
  *
  * The history is the record of feedback: statuses are read from it, and every start and result is published into
  * it while it still holds the answer. This control adds what the history cannot hold: the requests in flight, which concurrent requests for the
  * same answer share, and the results computed in this session, which an answer that returns (for example after a
  * local reset) reuses and records again instead of computing them again.
  */
final class FeedbackControl[F <: InteractionFormat](target: FeedbackTarget[F]) {
  type InteractionStateType = InteractionFormat.State[F]
  type GradingInfoType = InteractionFormat.Grading[F]
  type ScaffoldingInfoType = InteractionFormat.Scaffolding[F]
  private type Graded = GradedState[InteractionStateType, GradingInfoType]
  private type Grader = WorkbookInteractionGrader[InteractionStateType, GradingInfoType]
  private type Hint = HintValue[ScaffoldingInfoType]

  def interaction: WorkbookInteractionElement[F] = target.interaction

  private def history: InteractionHistory[F] = target.currentHistory

  private def graders: Seq[Grader] = target.interaction.gradingElements

  /** Per answer and requested graders (by key): the running grading, which requests share, and the results computed
    * in this session.
    */
  private val gradings = feedbackCache[(InteractionStateType, Seq[String]), Graded]("gradings") { case ((forState, requested), request) =>
    grading(forState, requested.toSet, request)
  }
  /** Per answer: the running hint, which requests share, and the hint computed in this session. */
  private val hints = feedbackCache[InteractionStateType, FeedbackRecord[Hint]]("hints")(hint)

  // STATUS

  /** The recorded grading of `forState`: pending, completed or not requested per grader. */
  def getCurrentStateOfGrading(forState: InteractionStateType): Graded = history.gradingForState(graders, forState)

  /** The recorded hint of `forState`: requested, ended or not requested. */
  def getCurrentStateOfScaffolding(forState: InteractionStateType): FeedbackState[Hint] = history.hintForState(forState)

  // GRADING

  def getOrCalculateGrading(forceGrading: Boolean = false): Future[Graded] = currentAnswer.fold(noAnswer)(getOrCalculateGrading(forceGrading, _))

  /** [[getOrCalculateGrading]] of the current answer, running only `requested` of the interaction's graders (a stage's,
    * [[it.evadid.workbook.reports.GradedPart]]); the results of the others are kept.
    */
  def getOrCalculateGradingOf(requested: Seq[Grader], forceGrading: Boolean): Future[Graded] =
    currentAnswer.fold(noAnswer)(getOrCalculateGrading(forceGrading, _, requested))

  /** Joins a pending grading of `forState`. Otherwise grades the graders without a completed result that run for
    * this request, and, when forced, also retries those whose result asks for it; the other results are kept. Graders
    * that read the history ([[WorkbookInteractionGrader.readsHistory]]) grade again whenever they run for the request:
    * their result holds for the history they read, which may have grown since (a slideshow returning to a slide).
    */
  def getOrCalculateGrading(forceGrading: Boolean, forState: InteractionStateType): Future[Graded] =
    getOrCalculateGrading(forceGrading, forState, graders)

  /** [[getOrCalculateGrading]] of `forState` for `requested` of the interaction's graders only. */
  def getOrCalculateGrading(forceGrading: Boolean, forState: InteractionStateType, requested: Seq[Grader]): Future[Graded] =
    shared(gradings, (forState, requested.map(_.key).distinct.sorted))(FeedbackControl.Request(forceGrading, _))

  /** Grades `forState` for `request`, reusing what was computed before ([[getOrCalculateGrading]]). */
  private def grading(forState: InteractionStateType, requested: Set[String], request: FeedbackControl.Request[Graded]): Future[Graded] = {
    val forceGrading = request.force
    val computed = request.computed
    val importance = importanceOf(forState)
    val completed = completedGrading(forState, computed)
    val selected = graders.filter(grader => requested(grader.key)).filter(grader => completed.graderResultMap.get(grader) match {
      case None => grader.shouldRunGrader(forceGrading, importance)
      case Some(result) => grader.readsHistory && grader.shouldRunGrader(forceGrading, importance) ||
        forceGrading && result.gradingStatus.shouldRetryExecution
    })
    val grading = if selected.isEmpty then Future.successful(completed) else {
      recordGradingStart(selected, forState)
      grade(selected, forState, forceGrading, importance)
        .map(_.merge(completed))(using target.execution.futureExecutionContext)
    }
    grading.map { graded =>
      publishFor(forState)(_.addGrading(graded))
      graded.fillMapForUnavailable(graders, GradingStatus.NotRequested)
    }(using ExecutionContext.parasitic)
  }

  /** The completed results of `forState`: recorded in the history or, where it has none, `computed` in this session. */
  private def completedGrading(forState: InteractionStateType, computed: Option[Graded]): Graded = {
    def finished(results: Map[Grader, GradingResult[InteractionStateType, GradingInfoType]]) =
      results.filter((_, result) => result.gradingStatus != GradingStatus.NotRequested && result.gradingStatus != GradingStatus.NotFinished)

    val recorded = finished(history.gradingForState(graders, forState).graderResultMap)
    val reused = finished(computed.fold(Map.empty)(_.graderResultMap)
      .collect { case (grader, result) if graders.exists(_.key == grader.key) => graders.find(_.key == grader.key).get -> result })
    GradedState(forState, reused ++ recorded)
  }

  /** Runs `selected` graders on `state`, each once, with the answers the history recorded (all of them loaded first where
    * a grader reads them) and the annotations of `state` ([[annotationReader]]), and collects their results.
    */
  private def grade(selected: Seq[Grader], state: InteractionStateType, forceGrading: Boolean, importance: UpdateImportance): Future[Graded] = {
    given ExecutionContext = target.execution.futureExecutionContext

    if selected.exists(_.readsHistory) then
      target.loadAll().recover { case _ => () }.flatMap(_ => gradeLoaded(selected, state, forceGrading, importance))
    else gradeLoaded(selected, state, forceGrading, importance)
  }

  private def gradeLoaded(selected: Seq[Grader], state: InteractionStateType, forceGrading: Boolean, importance: UpdateImportance): Future[Graded] = {
    given ExecutionContext = target.execution.futureExecutionContext

    val evidence = GradingEvidence.of(history, Some(annotationReader(state)))
    Future.traverse(selected.distinctBy(_.key))(grader => Try(grader.gradeStateSafe(state, forceGrading, importance, target.execution, evidence))
        .fold(Future.failed, identity).transform(outcome => Success(checked(grader, state, outcome))))
      .map(results => GradedState(state, results.map(result => result.grader -> result).toMap))
  }

  /** `grader`'s result for `state`; one that failed, is missing or belongs to another grader is reported and recorded
    * as the grader's error instead.
    */
  private def checked(grader: Grader, state: InteractionStateType,
      outcome: Try[GradingResult[InteractionStateType, GradingInfoType]]): GradingResult[InteractionStateType, GradingInfoType] =
    outcome.flatMap(result => Try {
      require(!InteractionEntry.isMissing(result) && Seq(result.grader, result.gradingStatus).forall(!InteractionEntry.isMissing(_)),
        "The grader returned no result")
      require(result.grader.key == grader.key, s"The grader returned the result of another grader (${result.grader.key})")
      result
    }).fold(error => {
      target.logger.logExceptionWarn(s"Recorded an error for the malformed result of grader ${grader.key} of ${interaction.keyForSerialization}", error)
      GradingResult(grader, state, GradingStatus.TestError(error))
    }, identity)

  private def recordGradingStart(selected: Seq[Grader], state: InteractionStateType): Unit = {
    val timestamp = Instant.now()
    target.publish(history => selected.foldLeft(history)(_.addGradingStart(state, _, timestamp)))
  }

  /** The importance the answer was recorded with (its latest event, [[InteractionHistory.latest]]); an answer without an
    * event has DEFAULT importance.
    */
  private def importanceOf(forState: InteractionStateType): UpdateImportance =
    InteractionHistory.latest(history.answerEvents.filter(_.newState == forState)).map(_.updateImportance).getOrElse(UpdateImportance.DEFAULT)

  // SCAFFOLDING

  /** Joins a pending hint of the current answer, returns its recorded one (a failed or stopped one only unless
    * `retryErrors`, [[FeedbackOutcome.shouldRetry]]), or asks the scaffolder.
    */
  def getOrCalculateScaffolding(retryErrors: Boolean = false): Future[FeedbackRecord[Hint]] =
    currentAnswer.fold(noAnswer)(forState => shared(hints, forState)(FeedbackControl.Request(retryErrors, _)))

  /** The hint of `forState`, reusing a recorded one unless `request` forces failed ones to be retried
    * ([[getOrCalculateScaffolding]]).
    */
  private def hint(forState: InteractionStateType, request: FeedbackControl.Request[FeedbackRecord[Hint]]): Future[FeedbackRecord[Hint]] = {
    val recorded = history.recordedHint(forState).orElse(request.computed)
    val hint = recorded.filterNot(record => request.force && record.outcome.shouldRetry).fold(requestHint(forState))(Future.successful)
    hint.map { record =>
      publishFor(forState)(_.addFeedback(record))
      record
    }(using ExecutionContext.parasitic)
  }

  /** Asks the scaffolder for a hint of `forState`, recording the request; a hint that cannot be written is recorded as
    * failed ([[FeedbackFailure.of]]).
    */
  private def requestHint(forState: InteractionStateType): Future[FeedbackRecord[Hint]] = target.interaction.scaffoldingElement match {
    case None => Future.failed(SerializedException.failed(FailureCause.Unavailable, "Cannot calculate scaffolding on an interaction without a scaffolder"))
    case Some(scaffolder) =>
      val source = InteractionFormat.hintSource(interaction.interactionFormat, scaffolder.scaffoldingEntity)
      val reference = InteractionFormat.referenceOf(interaction.interactionFormat, forState)
      target.publish(_.addFeedbackRequest(source, forState, Instant.now()))
      scaffolder.generateFeedbackSafe(forState, evidenceFor(forState), target.execution).transform { ended =>
        Success(FeedbackRecord(source, reference, ended.fold(error => FeedbackOutcome.Failed(FeedbackFailure.of(error), None),
          FeedbackOutcome.Completed(_)), Instant.now()))
      }(using ExecutionContext.parasitic)
  }

  /** What a hint about `forState` reads from the history when the scaffolder asks for it: the latest answer and the
    * grader results recorded for `forState`.
    */
  def evidenceFor(forState: InteractionStateType): ScaffoldingEvidence.Reader[InteractionStateType, GradingInfoType] = () =>
    ScaffoldingEvidence(history.latestAnswer, history.completedGradings(graders, forState).toList)

  // ANNOTATIONS

  private type Annotator[A] = WorkbookInteractionAnnotator[InteractionStateType, A]
  private type AnnotationKey = (InteractionStateType, AnnotationFormat[?, ?], AnnotationRequest)

  /** The running annotations, which requests share; completed ones are read from the history. */
  private val annotations = feedbackCache[AnnotationKey, FeedbackRecord[?]]("annotations") {
    case ((forState, format, request), context) =>
      // The key's format is one of this interaction's ([[getOrCalculateAnnotation]]), whose value type is its own.
      annotation(format.asInstanceOf[AnnotationFormat[InteractionStateType, Any]], forState, request, context.force)
  }
  /** The parts of the running annotations per format, until each is recorded. */
  private val annotationBuffers: Map[AnnotationFormat[?, ?], StreamedResults[RunKey, ?]] =
    interaction.annotators.map(annotator => annotator.format -> bufferOf(annotator)).toMap
  /** How to stop each running annotation, recording what it buffered. */
  private val annotationStops = State(Map.empty[StreamedResults.Request, () => Unit])

  private def bufferOf[A](annotator: Annotator[A]): StreamedResults[RunKey, A] =
    StreamedResults[RunKey, A](annotator.format.append)

  /** What a running annotation of `format` runs for: the answer, and the request where requests run side by side
    * ([[AnnotationFormat.concurrentRequests]]); otherwise one runs per answer, and a request stops another one's run.
    */
  private type RunKey = (InteractionStateType, AnnotationRequest)

  private def runKey(format: AnnotationFormat[?, ?], forState: InteractionStateType, request: AnnotationRequest): RunKey =
    (forState, if format.concurrentRequests then request else AnnotationRequest.OfAnswer)

  /** The annotator of `format` with its buffer; the format determines the value type of both. */
  private def annotatorOf[A](format: AnnotationFormat[InteractionStateType, A]): Option[(Annotator[A], StreamedResults[RunKey, A])] =
    interaction.annotators.find(annotator => annotator.format == format && interaction.interactionFormat.annotationFormats.contains(format)).map(annotator =>
      (annotator.asInstanceOf[Annotator[A]], annotationBuffers(format).asInstanceOf[StreamedResults[RunKey, A]]))

  /** Every change of the running annotations of `format`, for views that show their parts. */
  def runningAnnotations[A](format: AnnotationFormat[InteractionStateType, A]): Option[ObservableValue[Map[RunKey, StreamedResults.Running[A]]]] =
    annotatorOf(format).map(_._2.observable)

  /** The annotation of `format` for `forState` that `request` asks for (of a format whose requests run side by side;
    * otherwise the answer's one): running here, else as the history records it.
    */
  def getCurrentStateOfAnnotation[A](format: AnnotationFormat[InteractionStateType, A], forState: InteractionStateType,
      request: AnnotationRequest = AnnotationRequest.OfAnswer): FeedbackState[A] = {
    val asked = format.canonical(forState, request)
    annotatorOf(format).flatMap(_._2.running(runKey(format, forState, asked)))
      .fold(history.annotationForState(format, forState, asked))(running => FeedbackState.Running(Some(running.value), running.since))
  }

  /** Joins a running annotation of `format` for the current answer and `request`, returns its recorded one when that
    * answers `request` ([[AnnotationFormat.answers]]: e.g. a run of the requested main method), or generates it: the
    * request is recorded, parts are buffered while it runs, and the result is recorded. Like a forced grading, `force`
    * generates anew only a recorded annotation whose outcome asks for it ([[FeedbackOutcome.shouldRetry]]), so the
    * unchanged answer's completed annotation is not computed again.
    */
  def getOrCalculateAnnotation[A](format: AnnotationFormat[InteractionStateType, A], force: Boolean = false,
      request: AnnotationRequest = AnnotationRequest.OfAnswer): Future[FeedbackRecord[A]] =
    currentAnswer.fold(noAnswer)(forState => annotationOf(format, forState, request, force))

  /** The shared request for the annotation of `format` for `forState`; the key's format is the record's source. */
  private def annotationOf[A](format: AnnotationFormat[InteractionStateType, A], forState: InteractionStateType,
      request: AnnotationRequest, force: Boolean): Future[FeedbackRecord[A]] =
    shared(annotations, (forState, format, format.canonical(forState, request)))(FeedbackControl.Request(force, _))
      .map(record => record.as(FeedbackSource.Annotation(format)).get)(using ExecutionContext.parasitic)

  /** How graders and previews of `forState` read its annotations ([[GradingEvidence.annotations]]): as
    * [[getOrCalculateAnnotation]] for that answer, the value of a completed one, else its reason as the failure. Requests
    * for the same annotation share it; it is recorded only when `forState` is an answer of the history.
    */
  def annotationReader(forState: InteractionStateType): AnnotationReader[InteractionStateType] = new AnnotationReader[InteractionStateType] {
    def annotation[A](format: AnnotationFormat[InteractionStateType, A], request: AnnotationRequest, force: Boolean): Future[A] =
      annotationOf(format, forState, request, force).flatMap { record =>
        record.outcome match {
          case FeedbackOutcome.Completed(value) => Future.successful(value)
          case FeedbackOutcome.Stopped(_) => Future.failed(SerializedException(s"The ${format.name} annotation was stopped"))
          case FeedbackOutcome.Failed(failure, _) => Future.failed(failure.exception)
        }
      }(using ExecutionContext.parasitic)
  }

  /** The recorded annotation of `format` for `forState` that answers `request`, or a new one ([[getOrCalculateAnnotation]]). */
  private def annotation[A](format: AnnotationFormat[InteractionStateType, A], forState: InteractionStateType,
      request: AnnotationRequest, force: Boolean): Future[FeedbackRecord[A]] =
    history.recordedAnnotation(format, forState, Some(request))
      .filterNot(record => force && record.outcome.shouldRetry)
      .fold(annotate(format, forState, request))(Future.successful)

  private def annotate[A](format: AnnotationFormat[InteractionStateType, A], forState: InteractionStateType,
                             request: AnnotationRequest): Future[FeedbackRecord[A]] =
    annotatorOf(format) match {
      case None => Future.failed(SerializedException.failed(FailureCause.Unavailable, s"The interaction has no annotator of ${format.name}"))
      case Some((annotator, buffer)) =>
        val key = runKey(format, forState, request)
        // The answer shows one run: a running one for another request (another main method) stops.
        buffer.running(key).flatMap(running => annotationStops.now().get(running.request)).foreach(_())
        // Making room: the oldest runs beyond the annotator's limit stop and are recorded as such.
        buffer.keys.toSeq.flatMap(buffer.running(_)).sortBy(_.order).dropRight(annotator.maxConcurrentRuns - 1)
          .flatMap(running => annotationStops.now().get(running.request)).foreach(_())
        val requested = Instant.now()
        val source = FeedbackSource.Annotation(format)
        publishFor(forState)(_.addFeedbackRequest(source, forState, requested))
        val running = buffer.start(key, format.empty(forState, request), requested)
        val result = Promise[FeedbackRecord[A]]()
        /** Claimed by the first of completion, failure and stop. */
        val outcome = Promise[Unit]()

        /** Records the outcome once. It holds no lock while it reads and updates the answer's states: their observers run
          * under their own locks, which may be on their way here (an answer change starting this annotation again).
          */
        def finish(ended: A => FeedbackOutcome[A]): Unit =
          if buffer.isRunning(key, running) && outcome.trySuccess(()) then {
            val record = FeedbackRecord(source, history.referenceOf(forState), ended(buffer.running(key).get.value), Instant.now())
            // Recorded before the buffer ends, so views never show the request without its parts.
            publishFor(forState)(_.addFeedback(record))
            buffer.end(key, running)
            annotationStops.update(_ - running.request)
            result.trySuccess(record)
          }

        // A part that cannot be added (the format's append rejects it) is reported and ignored; the run goes on.
        def addPart(part: A): Unit = Try {
          require(!InteractionEntry.isMissing(part), "The part is missing")
          buffer.add(key, running, part)
        }.failed.foreach(error =>
          target.logger.logExceptionWarn(s"Ignored a malformed part of the ${format.name} annotation of ${interaction.keyForSerialization}", error))

        Try(annotator.annotate(forState, request, target.execution, addPart)) match {
          case Failure(error) => finish(parts => FeedbackOutcome.Failed(FeedbackFailure.of(error), Some(parts)))
          case Success(run) =>
            annotationStops.update(_.updated(running.request, () => {
              finish(parts => FeedbackOutcome.Stopped(Some(parts)));
              run.cancel()
            }))
            run.result.onComplete {
              case Success(value) if InteractionEntry.isMissing(value) =>
                val missing = IllegalStateException("The annotator completed without a result")
                target.logger.logExceptionWarn(s"Recorded the missing ${format.name} annotation of ${interaction.keyForSerialization} as failed", missing)
                finish(parts => FeedbackOutcome.Failed(FeedbackFailure.of(missing), Some(parts)))
              case Success(value) => finish(_ => FeedbackOutcome.Completed(value))
              // The run's parts have the format's value type.
              case Failure(AnnotationRun.Ended(part)) => finish(parts => FeedbackOutcome.Completed(format.append(parts, part.asInstanceOf[A])))
              case Failure(error) => finish(parts => FeedbackOutcome.Failed(FeedbackFailure.of(error), Some(parts)))
            }(using ExecutionContext.parasitic)
        }
        result.future
    }

  /** Annotates the current answer with each annotator that runs automatically for answers of `importance`, reusing
    * recorded annotations.
    */
  def annotateAutomatically(importance: UpdateImportance): Unit =
    interaction.annotators.filter(_.runningBehavior.runsAutomatically(importance)).foreach(annotateAutomatically)

  private def annotateAutomatically[A](annotator: Annotator[A]): Unit =
    getOrCalculateAnnotation(annotator.format).failed.foreach(warnUnlessEnded(s"Could not annotate ${interaction.keyForSerialization} automatically"))(
      using ExecutionContext.parasitic)

  /** Grades the current answer with the graders that run automatically for it; a failure is reported. */
  def gradeAutomatically(): Unit =
    getOrCalculateGrading().failed.foreach(warnUnlessEnded(s"Could not grade ${interaction.keyForSerialization} automatically"))(
      using ExecutionContext.parasitic)

  /** Reports a failure of a run nobody waits for; one cancelled because its session ended is expected. */
  private def warnUnlessEnded(what: String)(error: Throwable): Unit = error match {
    case _: CancellationException => ()
    case _ => target.logger.logExceptionWarn(what, error)
  }

  /** Stops the running annotation of `format` for the current answer that `request` asks for (of a format whose requests
    * run side by side; otherwise the answer's one), recording what it buffered as stopped.
    */
  def stopAnnotation[A](format: AnnotationFormat[InteractionStateType, A], request: AnnotationRequest = AnnotationRequest.OfAnswer): Unit =
    currentAnswer.foreach { forState =>
      annotatorOf(format).flatMap(_._2.running(runKey(format, forState, format.canonical(forState, request))))
        .flatMap(running => annotationStops.now().get(running.request)).foreach(_())
    }

  // SHARED REQUESTS

  /** Records feedback of `forState` while the history still holds that answer; feedback of an answer that was
    * superseded and cleaned up meanwhile is dropped.
    */
  private def publishFor(forState: InteractionStateType)(transition: InteractionHistory[F] => InteractionHistory[F]): Unit =
    target.publish(history => if history.answerEvents.exists(_.newState == forState) then transition(history) else history)

  private def currentAnswer: Option[InteractionStateType] = history.latestAnswer.map(_.value)

  private def noAnswer[A]: Future[A] = Future.failed(SerializedException("Cannot request feedback without a current answer"))

  /** A cache of feedback per request key: it shares running requests and keeps results of the latest
    * [[FeedbackControl.feedbackCacheCapacity]] keys. `calculate` computes a key's feedback for a request; a load
    * without one (none here) is an unforced request.
    */
  private def feedbackCache[K, A](what: String)(calculate: (K, FeedbackControl.Request[A]) => Future[A])
  : EvaDataCacheWithContext[K, FeedbackControl.Request[A], A] =
    EvaDataCacheWithContext(ConsoleLogger(s"Feedback $what of ${interaction.keyForSerialization}"),
      AsyncCacheFunctionWithContext[K, FeedbackControl.Request[A], A](key => request => calculate(key, request.getOrElse(FeedbackControl.Request(false, None)))),
      capacity = Some(FeedbackControl.feedbackCacheCapacity))

  /** Joins a running request for `key`, or computes it for the request that `request` makes from the result computed
    * for `key` in this session (if kept), registered before it starts, so a request it causes (an automatic grading of
    * the start events it records) joins it ([[EvaDataCacheWithContext.loadWithContext]]). A replaced session starts
    * nothing.
    */
  private def shared[K, A](cache: EvaDataCacheWithContext[K, FeedbackControl.Request[A], A], key: K)(
      request: Option[A] => FeedbackControl.Request[A]): Future[A] =
    if !target.isCurrent then Future.failed(new CancellationException("Feedback session ended"))
    else cache.loadWithContext(key)(request)
}

object FeedbackControl {
  /** The context of a feedback request: whether it is forced (a forced grading, hints that retry errors, a forced
    * annotation) and the feedback computed for its key in this session.
    */
  private final case class Request[A](force: Boolean, computed: Option[A])

  /** Answers per interaction whose computed feedback is kept: drafts are unbounded, and the history records results. */
  val feedbackCacheCapacity: Int = 1024
}
