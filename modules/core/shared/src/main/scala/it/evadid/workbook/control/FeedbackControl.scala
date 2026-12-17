package it.evadid.workbook.control


import it.evadid.core.datastructures.state.State
import it.evadid.core.datastructures.storage.{AsyncCacheFunctionWithContext, EvaDataCacheWithContext}
import it.evadid.util.logging.derived.ConsoleLogger
import it.evadid.distribution.command.SerializedException
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.grading.{GradedState, GradingHistory, GradingResult, GradingStatus, WorkbookInteractionGrader}
import it.evadid.workbook.abstractions.scaffolding.{ScaffoldingEvidence, ScaffoldingResult, ScaffoldingStatus}
import it.evadid.workbook.abstractions.annotation.{
  AnnotationFormat, AnnotationRecord, AnnotationRequest, AnnotationState, AnnotationStatus,
  WorkbookInteractionAnnotator
}
import it.evadid.core.datastructures.state.observable.ObservableValue
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.history.InteractionHistory

import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.util.logging.Logger
import it.evadid.workbook.model.InteractionEntry

import java.time.Instant
import scala.concurrent.{ExecutionContext, Future, Promise}
import java.util.concurrent.CancellationException
import scala.util.{Failure, Success, Try}

/** How feedback reads and records the history of its interaction in one session. */
trait FeedbackTarget[F <: InteractionFormat] {
  def interaction: WorkbookInteractionElement[F]

  def currentHistory: InteractionHistory[F]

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
  private type Hint = ScaffoldingResult[InteractionStateType, ScaffoldingInfoType]

  def interaction: WorkbookInteractionElement[F] = target.interaction

  private def history: InteractionHistory[F] = target.currentHistory

  private def graders: Seq[Grader] = target.interaction.gradingElements

  /** Per answer: the running grading, which requests share, and the results computed in this session. */
  private val gradings = feedbackCache[InteractionStateType, Graded]("gradings")(grading)
  /** Per answer: the running hint, which requests share, and the hint computed in this session. */
  private val hints = feedbackCache[InteractionStateType, Hint]("hints")(hint)

  // STATUS

  /** The recorded grading of `forState`: pending, completed or not requested per grader. */
  def getCurrentStateOfGrading(forState: InteractionStateType): Graded = history.gradingForState(graders, forState)

  /** The recorded hint of `forState`, pending or completed; `None` when none was requested. */
  def getCurrentStateOfScaffolding(forState: InteractionStateType): Option[Hint] = history.scaffoldingForState(forState)

  // GRADING

  def getOrCalculateGrading(forceGrading: Boolean = false): Future[Graded] = currentAnswer.fold(noAnswer)(getOrCalculateGrading(forceGrading, _))

  /** Joins a pending grading of `forState`. Otherwise grades the graders without a completed result that run for
    * this request, and, when forced, also retries those whose result asks for it; the other results are kept. Graders
    * that read the history ([[WorkbookInteractionGrader.readsHistory]]) grade again whenever they run for the request:
    * their result holds for the history they read, which may have grown since (a slideshow returning to a slide).
    */
  def getOrCalculateGrading(forceGrading: Boolean, forState: InteractionStateType): Future[Graded] =
    shared(gradings, forState)(FeedbackControl.Request(forceGrading, _))

  /** Grades `forState` for `request`, reusing what was computed before ([[getOrCalculateGrading]]). */
  private def grading(forState: InteractionStateType, request: FeedbackControl.Request[Graded]): Future[Graded] = {
    val forceGrading = request.force
    val computed = request.computed
    val importance = importanceOf(forState)
    val completed = completedGrading(forState, computed)
    val selected = graders.filter(grader => completed.graderResultMap.get(grader) match {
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

  /** Runs `selected` graders on `state`, each once, with the answers the history recorded, and collects their results. */
  private def grade(selected: Seq[Grader], state: InteractionStateType, forceGrading: Boolean, importance: UpdateImportance): Future[Graded] = {
    given ExecutionContext = target.execution.futureExecutionContext

    val answers = GradingHistory.of(history)
    Future.traverse(selected.distinctBy(_.key))(grader => Try(grader.gradeStateSafe(state, forceGrading, importance, target.execution, answers))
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

  /** Joins a pending hint of the current answer, returns its completed hint (an error only unless `retryErrors`), or
    * asks the scaffolder.
    */
  def getOrCalculateScaffolding(retryErrors: Boolean = false): Future[Hint] =
    currentAnswer.fold(noAnswer)(forState => shared(hints, forState)(FeedbackControl.Request(retryErrors, _)))

  /** The hint of `forState`, reusing a completed one unless `request` forces errors to be retried
    * ([[getOrCalculateScaffolding]]).
    */
  private def hint(forState: InteractionStateType, request: FeedbackControl.Request[Hint]): Future[Hint] = {
    val completed = history.completedScaffolding(forState).orElse(request.computed)
    val hint = completed.filterNot(result => request.force && result.scaffoldingStatus.isError).fold(requestHint(forState))(Future.successful)
    hint.map { result =>
      publishFor(forState)(_.addScaffolding(result))
      result
    }(using ExecutionContext.parasitic)
  }

  private def requestHint(forState: InteractionStateType): Future[Hint] = target.interaction.scaffoldingElement match {
    case None => Future.failed(SerializedException("Cannot calculate scaffolding on an interaction without a scaffolder"))
    case Some(scaffolder) =>
      target.publish(_.addScaffolding(ScaffoldingResult(forState, ScaffoldingStatus.ScaffoldingRequestedButNotFinished(), scaffolder.scaffoldingEntity, None)))
      scaffolder.generateFeedbackSafe(forState, evidenceFor(forState), target.execution)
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
  private val annotations = feedbackCache[AnnotationKey, AnnotationRecord[?]]("annotations") {
    case ((forState, format, request), context) =>
      // The key's format is one of this interaction's ([[getOrCalculateAnnotation]]), whose value type is its own.
      annotation(format.asInstanceOf[AnnotationFormat[InteractionStateType, Any]], forState, request, context.force)
  }
  /** The parts of the running annotations per format, until each is recorded. */
  private val annotationBuffers: Map[AnnotationFormat[?, ?], StreamedResults[InteractionStateType, ?]] =
    interaction.annotationElements.map(annotator => annotator.format -> bufferOf(annotator)).toMap
  /** How to stop each running annotation, recording what it buffered. */
  private val annotationStops = State(Map.empty[StreamedResults.Request, () => Unit])

  private def bufferOf[A](annotator: Annotator[A]): StreamedResults[InteractionStateType, A] =
    StreamedResults[InteractionStateType, A](annotator.format.append)

  /** The annotator of `format` with its buffer; the format determines the value type of both. */
  private def annotatorOf[A](format: AnnotationFormat[InteractionStateType, A]): Option[(Annotator[A], StreamedResults[InteractionStateType, A])] =
    interaction.annotationElements.find(annotator => annotator.format == format && interaction.interactionFormat.annotationFormats.contains(format)).map(annotator =>
      (annotator.asInstanceOf[Annotator[A]], annotationBuffers(format).asInstanceOf[StreamedResults[InteractionStateType, A]]))

  /** Every change of the running annotations of `format`, for views that show their parts. */
  def runningAnnotations[A](format: AnnotationFormat[InteractionStateType, A]): Option[ObservableValue[Map[InteractionStateType, StreamedResults.Running[A]]]] =
    annotatorOf(format).map(_._2.observable)

  /** The annotation of `format` for `forState`: running here, else as the history records it; `None` when none was
    * requested.
    */
  def getCurrentStateOfAnnotation[A](format: AnnotationFormat[InteractionStateType, A], forState: InteractionStateType): Option[AnnotationState[A]] =
    annotatorOf(format).flatMap(_._2.running(forState)).map(running => AnnotationState.Running(running.value, running.since))
      .orElse(history.annotationForState(format, forState))

  /** Joins a running annotation of `format` for the current answer and `request`, returns its recorded one when that
    * answers `request` ([[AnnotationFormat.answers]]: e.g. a run of the requested main method), or generates it: the
    * request is recorded, parts are buffered while it runs, and the result is recorded. Like a forced grading, `force`
    * generates anew only a recorded annotation whose status asks for it ([[AnnotationStatus.shouldRetry]]), so the
    * unchanged answer's completed annotation is not computed again.
    */
  def getOrCalculateAnnotation[A](format: AnnotationFormat[InteractionStateType, A], force: Boolean = false,
      request: AnnotationRequest = AnnotationRequest.OfAnswer): Future[AnnotationRecord[A]] =
    currentAnswer.fold(noAnswer)(forState => shared(annotations, (forState, format, request))(FeedbackControl.Request(force, _))
      .map(_.asInstanceOf[AnnotationRecord[A]])(using ExecutionContext.parasitic))

  /** The recorded annotation of `format` for `forState` that answers `request`, or a new one ([[getOrCalculateAnnotation]]). */
  private def annotation[A](format: AnnotationFormat[InteractionStateType, A], forState: InteractionStateType,
      request: AnnotationRequest, force: Boolean): Future[AnnotationRecord[A]] =
    history.completedAnnotation(format, forState).filter(record => format.answers(forState, record.value, request))
      .filterNot(record => force && record.status.shouldRetry)
      .fold(annotate(format, forState, request))(Future.successful)

  private def annotate[A](format: AnnotationFormat[InteractionStateType, A], forState: InteractionStateType,
                             request: AnnotationRequest): Future[AnnotationRecord[A]] =
    annotatorOf(format) match {
      case None => Future.failed(SerializedException(s"The interaction has no annotator of ${format.name}"))
      case Some((annotator, buffer)) =>
        // The answer shows one run: a running one for another request (another main method) stops.
        buffer.running(forState).flatMap(running => annotationStops.now().get(running.request)).foreach(_())
        // Making room: the oldest runs beyond the annotator's limit stop and are recorded as such.
        buffer.keys.toSeq.flatMap(buffer.running(_)).sortBy(_.order).dropRight(annotator.maxConcurrentRuns - 1)
          .flatMap(running => annotationStops.now().get(running.request)).foreach(_())
        val requested = Instant.now()
        publishFor(forState)(_.addAnnotationRequest(forState, format, requested))
        val running = buffer.start(forState, format.empty(forState, request), requested)
        val result = Promise[AnnotationRecord[A]]()
        /** Claimed by the first of completion, failure and stop. */
        val outcome = Promise[Unit]()

        /** Records the outcome once. It holds no lock while it reads and updates the answer's states: their observers run
          * under their own locks, which may be on their way here (an answer change starting this annotation again).
          */
        def finish(status: AnnotationStatus, value: A => A): Unit =
          if buffer.isRunning(forState, running) && outcome.trySuccess(()) then {
            val record = AnnotationRecord(history.referenceOf(forState), format, status, value(buffer.running(forState).get.value), Instant.now())
            // Recorded before the buffer ends, so views never show the request without its parts.
            publishFor(forState)(_.addAnnotation(record))
            buffer.end(forState, running)
            annotationStops.update(_ - running.request)
            result.trySuccess(record)
          }

        // A part that cannot be added (the format's append rejects it) is reported and ignored; the run goes on.
        def addPart(part: A): Unit = Try {
          require(!InteractionEntry.isMissing(part), "The part is missing")
          buffer.add(forState, running, part)
        }.failed.foreach(error =>
          target.logger.logExceptionWarn(s"Ignored a malformed part of the ${format.name} annotation of ${interaction.keyForSerialization}", error))

        Try(annotator.annotate(forState, request, target.execution, addPart)) match {
          case Failure(error) => finish(AnnotationStatus.Failed(messageOf(error)), identity)
          case Success(run) =>
            annotationStops.update(_.updated(running.request, () => {
              finish(AnnotationStatus.Stopped, identity);
              run.cancel()
            }))
            run.result.onComplete {
              case Success(value) if InteractionEntry.isMissing(value) =>
                target.logger.logExceptionWarn(s"Recorded the missing ${format.name} annotation of ${interaction.keyForSerialization} as failed",
                  IllegalStateException("The annotator completed without a result"))
                finish(AnnotationStatus.Failed("The annotator completed without a result"), identity)
              case Success(value) => finish(AnnotationStatus.Completed, _ => value)
              case Failure(error) => finish(AnnotationStatus.Failed(messageOf(error)), identity)
            }(using ExecutionContext.parasitic)
        }
        result.future
    }

  /** Annotates the current answer with each annotator that runs automatically for answers of `importance`, reusing
    * recorded annotations.
    */
  def annotateAutomatically(importance: UpdateImportance): Unit =
    interaction.annotationElements.filter(_.runningBehavior.runsAutomatically(importance)).foreach(annotateAutomatically)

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

  /** Stops the running annotation of `format` for the current answer, recording what it buffered as stopped. */
  def stopAnnotation(format: AnnotationFormat[InteractionStateType, ?]): Unit =
    currentAnswer.foreach(forState => stopAnnotations((state, running) => state == forState && running == format))

  private def stopAnnotations(selected: (InteractionStateType, AnnotationFormat[?, ?]) => Boolean): Unit =
    annotationBuffers.toSeq.flatMap((format, buffer) => buffer.keys.filter(selected(_, format)).flatMap(buffer.running(_)))
      .flatMap(running => annotationStops.now().get(running.request)).foreach(_())

  private def messageOf(error: Throwable): String = Option(error.getMessage).getOrElse(error.toString)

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
