package it.evadid.workbook.control


import it.evadid.vm.conversion.layer.Messages
import it.evadid.core.datastructures.state.{Freshness, LatestResult, Loadable, State}
import it.evadid.core.datastructures.language.MessageText
import it.evadid.core.datastructures.storage.{AsyncCacheFunctionWithContext, EvaDataCacheWithContext}
import it.evadid.core.util.logging.derived.ConsoleLogger
import it.evadid.core.util.error.SerializedException
import it.evadid.workbook.abstractions.{InteractionFormat, ScaffolderReference, StateReference, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.grading.{Assessment, GradedState, GradingEvidence, GradingResult, WorkbookInteractionGrader}
import it.evadid.workbook.abstractions.scaffolding.{HintRequest, Hint as HintValue, ScaffoldingEvidence}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationReader, AnnotationRequest, WorkbookInteractionAnnotator}
import it.evadid.workbook.abstractions.feedback.{FeedbackFailure, FeedbackOutcome, FeedbackRecord, FeedbackRun, FeedbackSource, FeedbackState}
import it.evadid.core.util.error.FailureCause
import it.evadid.core.datastructures.state.observable.ObservableValue
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.interactions.gpt.chat.TaskChat
import it.evadid.workbook.reports.GradedPart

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

/** Grading, hints and annotations of one interaction in one session, all through one request path.
  *
  * The history is the record of feedback: statuses are read from it, and every request and result is published into
  * it while it still holds the answer. This control adds what the history cannot hold: the requests in flight, which
  * concurrent requests for the same answer share, the parts of running ones, how to stop them, and the results computed
  * in this session, which an answer that returns (for example after a local reset) reuses and records again instead of
  * computing them again. Each kind only says what it asks for ([[reuseOrRun]]) and how its producer starts a
  * [[FeedbackRun]] ([[run]]).
  */
final class FeedbackControl[F <: InteractionFormat](target: FeedbackTarget[F]) {
  type InteractionStateType = InteractionFormat.State[F]
  type GradingInfoType = InteractionFormat.Grading[F]
  type ScaffoldingInfoType = InteractionFormat.Scaffolding[F]
  private type Graded = GradedState[InteractionStateType, GradingInfoType]
  private type Grader = WorkbookInteractionGrader[InteractionStateType, GradingInfoType]
  private type GradingRecord = FeedbackRecord[Assessment[GradingInfoType]]
  private type Hint = HintValue[ScaffoldingInfoType]

  def interaction: WorkbookInteractionElement[F] = target.interaction

  private def history: InteractionHistory[F] = target.currentHistory

  private def graders: Seq[Grader] = target.interaction.gradingElements

  /** Per answer and grader: the running grading, which requests share, and the one computed in this session; none
    * where the grader did not run for the request.
    */
  private val gradings = feedbackCache[(InteractionStateType, Grader), Option[GradingRecord]]("gradings") {
    case ((forState, grader), request) => grading(grader, forState, request)
  }
  private val gradingRuns = Runs[(InteractionStateType, String), Assessment[GradingInfoType]]((_, last) => last, Int.MaxValue)
  /** Per answer, part, scaffolder and request: the running hint, which requests share, and the hint on the answer computed in
    * this session.
    */
  private val hints = feedbackCache[(InteractionStateType, GradedPart[F], ScaffolderReference, HintRequest), FeedbackRecord[Hint]]("hints") {
    case ((forState, part, scaffolder, request), context) => hint(forState, part, scaffolder, request, context)
  }
  private val hintRuns = Runs[(InteractionStateType, ScaffolderReference, HintRequest), Hint]((_, last) => last, Int.MaxValue)
  /** Per chat scaffolder ([[it.evadid.workbook.abstractions.scaffolding.WorkbookInteractionScaffolder.answersQuestions]]):
    * when its last request ends. A chat's requests are asked one after another, each once the one before has ended
    * (answered or failed), so that it reads the chat with that reply.
    */
  private val chatTurns = State(Map.empty[ScaffolderReference, Future[Unit]])

  // STATUS

  /** The recorded grading of `forState`: pending, completed or not requested per grader. */
  def getCurrentStateOfGrading(forState: InteractionStateType): Graded = history.gradingForState(graders, forState)

  /** The recorded hint of `scaffolder` on `forState` ([[HintRequest.OfAnswer]]): requested, ended or not requested; the
    * task's hints are [[InteractionHistory.taskHints]].
    */
  def getCurrentStateOfScaffolding(scaffolder: ScaffolderReference, forState: InteractionStateType): FeedbackState[Hint] =
    history.hintForState(scaffolder, forState)

  // GRADING

  def getOrCalculateGrading(forceGrading: Boolean = false): Future[Graded] = currentAnswer.fold(noAnswer)(getOrCalculateGrading(forceGrading, _))

  /** [[getOrCalculateGrading]] of the current answer, running only `requested` of the interaction's graders (a stage's,
    * [[it.evadid.workbook.reports.GradedPart]]); the results of the others are kept.
    */
  def getOrCalculateGradingOf(requested: Seq[Grader], forceGrading: Boolean): Future[Graded] =
    currentAnswer.fold(noAnswer)(getOrCalculateGrading(forceGrading, _, requested))

  /** Joins the pending gradings of `forState`. Otherwise grades with the graders without a completed result that run for
    * this request, and, when forced, also retries those whose result asks for it; the other results are kept. Graders
    * that read the history ([[WorkbookInteractionGrader.readsHistory]]) grade again whenever they run for the request:
    * their result holds for the history they read, which may have grown since (a slideshow returning to a slide).
    */
  def getOrCalculateGrading(forceGrading: Boolean, forState: InteractionStateType): Future[Graded] =
    getOrCalculateGrading(forceGrading, forState, graders)

  /** [[getOrCalculateGrading]] of `forState` for `requested` of the interaction's graders only. */
  def getOrCalculateGrading(forceGrading: Boolean, forState: InteractionStateType, requested: Seq[Grader]): Future[Graded] = {
    given ExecutionContext = ExecutionContext.parasitic

    val asked = graders.filter(grader => requested.exists(_.key == grader.key)).distinctBy(_.key)
    Future.traverse(asked)(grader => shared(gradings, (forState, grader))(FeedbackControl.Request(forceGrading, _)).map(grader -> _))
      .map { ran =>
        val results = graders.distinctBy(_.key).flatMap(grader => ran.collectFirst { case (`grader`, record) => record }
          .getOrElse(history.recordedGrading(grader, forState)).map(record => grader -> resultOf(grader, forState, record)))
        GradedState(forState, results.toMap).withNotRequested(graders)
      }
  }

  /** The grading of `forState` by `grader` for `request` ([[getOrCalculateGrading]]); none where the grader does not
    * run for it and recorded none.
    */
  private def grading(grader: Grader, forState: InteractionStateType, request: FeedbackControl.Request[Option[GradingRecord]]): Future[Option[GradingRecord]] = {
    val recorded = history.recordedGrading(grader, forState)
    val computed = request.computed.flatten
    if !grader.shouldRunGrader(request.force, importanceOf(forState)) then Future.successful(reused(forState, recorded, computed))
    else reuseOrRun(forState, recorded, computed, request.force, rerun = grader.readsHistory)(
      run(InteractionFormat.gradingSource(interaction.interactionFormat, grader.reference), s"grading of grader ${grader.key}", forState, gradingRuns, (forState, grader.key), None,
        assessment => !InteractionEntry.isMissing(assessment) && !InteractionEntry.isMissing(assessment.verdict))(_ =>
        FeedbackRun.of(assess(grader, forState)))).map(Some(_))(using ExecutionContext.parasitic)
  }

  /** `grader`'s assessment of `state`, with the answers the history recorded (all of them loaded first where the grader
    * reads them) and the annotations of `state` ([[annotationReader]]).
    */
  private def assess(grader: Grader, state: InteractionStateType): Future[Assessment[GradingInfoType]] = {
    given ExecutionContext = target.execution.futureExecutionContext

    def graded = grader.gradeStateSafe(state, target.execution, GradingEvidence.of(history, Some(annotationReader(state))))

    if grader.readsHistory then target.loadAll().recover { case _ => () }.flatMap(_ => graded) else graded
  }

  private def resultOf(grader: Grader, state: InteractionStateType, record: GradingRecord): GradingResult[InteractionStateType, GradingInfoType] =
    GradingResult(grader, state, FeedbackState.Ended(record.outcome, record.time))

  /** The importance the answer was recorded with (its latest event, [[InteractionHistory.latest]]); an answer without an
    * event has DEFAULT importance.
    */
  private def importanceOf(forState: InteractionStateType): UpdateImportance =
    InteractionHistory.latest(history.answerEvents.filter(_.newState == forState)).map(_.updateImportance).getOrElse(UpdateImportance.DEFAULT)

  // HINTS

  /** Asks the scaffolder of `part` (the interaction, or a stage of it) that `scaffolder` refers to what `request` asks with the current answer. A hint on the answer joins
    * a pending one of the scaffolder and current answer or returns its recorded one (a failed or stopped one only unless
    * `retryErrors`, [[FeedbackOutcome.shouldRetry]]), except of a scaffolder giving its hints step by step, which gives
    * its next one; a question joins the same pending question and is otherwise asked anew. The hint records the request
    * it answers ([[HintValue.request]]).
    */
  def getOrCalculateScaffolding(scaffolder: ScaffolderReference, retryErrors: Boolean = false,
      request: HintRequest = HintRequest.OfAnswer, part: GradedPart[F] = GradedPart.whole(interaction)): Future[FeedbackRecord[Hint]] =
    currentAnswer.fold(noAnswer)(forState => shared(hints, (forState, part, scaffolder, request))(FeedbackControl.Request(retryErrors, _)))

  /** The hint of `part`'s scaffolder `reference` for `request` with `forState` ([[getOrCalculateScaffolding]]). */
  private def hint(forState: InteractionStateType, part: GradedPart[F], reference: ScaffolderReference, request: HintRequest,
      context: FeedbackControl.Request[FeedbackRecord[Hint]]): Future[FeedbackRecord[Hint]] = {
    val scaffolder = part.scaffolders.find(_.reference == reference)
    def ask = scaffolder match {
      case None => Future.failed(SerializedException.failed(FailureCause.Unavailable, "The interaction has no such scaffolder"))
      case Some(scaffolder) if request != HintRequest.OfAnswer && !scaffolder.answersQuestions =>
        Future.failed(SerializedException.failed(FailureCause.Unavailable, "The scaffolder answers no questions"))
      case Some(scaffolder) =>
        def generate = scaffolder.generateFeedbackSafe(forState, request, evidenceFor(forState, part), target.execution)
          .map(_.copy(request = request))(using ExecutionContext.parasitic)

        run(InteractionFormat.hintSource(interaction.interactionFormat, reference), "hint", forState, hintRuns, (forState, reference, request), None)(_ =>
          FeedbackRun.of(if scaffolder.answersQuestions then inTurn(reference)(generate) else generate))
    }

    // A scaffolder giving its hints step by step gives the next one with every request ([[WorkbookInteractionScaffolder.hintSteps]]).
    val reusesHint = request == HintRequest.OfAnswer && scaffolder.forall(_.hintSteps.isEmpty)
    if reusesHint then reuseOrRun(forState, history.recordedHint(reference, forState), context.computed, context.force)(ask) else ask
  }

  /** `ask`, started once the chat's last request of `scaffolder` has ended ([[chatTurns]]). */
  private def inTurn[A](scaffolder: ScaffolderReference)(ask: => Future[A]): Future[A] = {
    given ExecutionContext = ExecutionContext.parasitic

    val turn = Promise[Unit]()
    val before = Promise[Future[Unit]]()
    chatTurns.update { turns =>
      before.success(turns.getOrElse(scaffolder, Future.unit))
      turns.updated(scaffolder, turn.future)
    }
    before.future.flatten.transformWith(_ => ask).andThen(_ => turn.success(()))
  }

  /** What a hint with `forState` reads from the history when a scaffolder of `part` asks for it: the latest answer, the
    * part's grader results recorded for `forState`, the task's hints of every scaffolder and its chat ending with `forState`.
    */
  def evidenceFor(forState: InteractionStateType, part: GradedPart[F] = GradedPart.whole(interaction)): ScaffoldingEvidence.Reader[InteractionStateType, GradingInfoType, ScaffoldingInfoType] = () =>
    ScaffoldingEvidence(history.latestAnswer, history.recordedGradings(part.graders, forState).toList, history.taskHints,
      language => TaskChat.of(part, history, forState, language, Instant.now()))

  // ANNOTATIONS

  private type Annotator[A] = WorkbookInteractionAnnotator[InteractionStateType, A]
  private type AnnotationKey = (InteractionStateType, AnnotationFormat[?, ?], AnnotationRequest)

  /** The running annotations, which requests share, and those computed in this session. */
  private val annotations = feedbackCache[AnnotationKey, FeedbackRecord[?]]("annotations") {
    case ((forState, format, request), context) =>
      // The key's format is one of this interaction's ([[getOrCalculateAnnotation]]), whose value type is its own.
      annotation(format.asInstanceOf[AnnotationFormat[InteractionStateType, Any]], forState, request,
        context.asInstanceOf[FeedbackControl.Request[FeedbackRecord[Any]]])
  }
  /** The running annotations per format. */
  private val annotationRuns: Map[AnnotationFormat[?, ?], Runs[RunKey, ?]] =
    interaction.annotators.map(annotator => annotator.format -> runsOf(annotator)).toMap

  private def runsOf[A](annotator: Annotator[A]): Runs[RunKey, A] =
    Runs[RunKey, A](annotator.format.append, annotator.maxConcurrentRuns, key => annotator.limited(key._2))

  /** What a running annotation of `format` runs for: the answer, and the request where requests run side by side
    * ([[AnnotationFormat.concurrentRequests]]); otherwise one runs per answer, and a request stops another one's run.
    */
  private type RunKey = (InteractionStateType, AnnotationRequest)

  private def runKey(format: AnnotationFormat[?, ?], forState: InteractionStateType, request: AnnotationRequest): RunKey =
    (forState, if format.concurrentRequests then request else AnnotationRequest.OfAnswer)

  /** The annotator of `format` with its runs; the format determines the value type of both. */
  private def annotatorOf[A](format: AnnotationFormat[InteractionStateType, A]): Option[(Annotator[A], Runs[RunKey, A])] =
    interaction.annotators.find(annotator => annotator.format == format && interaction.interactionFormat.annotationFormats.contains(format)).map(annotator =>
      (annotator.asInstanceOf[Annotator[A]], annotationRuns(format).asInstanceOf[Runs[RunKey, A]]))

  /** Every change of the running annotations of `format`, for views that show their parts. */
  def runningAnnotations[A](format: AnnotationFormat[InteractionStateType, A]): Option[ObservableValue[Map[RunKey, StreamedResults.Running[Option[A]]]]] =
    annotatorOf(format).map(_._2.parts.observable)

  /** The annotation of `format` for `forState` that `request` asks for (of a format whose requests run side by side;
    * otherwise the answer's one): running here, else as the history records it.
    */
  def getCurrentStateOfAnnotation[A](format: AnnotationFormat[InteractionStateType, A], forState: InteractionStateType,
      request: AnnotationRequest = AnnotationRequest.OfAnswer): FeedbackState[A] = {
    val asked = canonicalOf(format, forState, request)
    annotatorOf(format).flatMap(_._2.parts.running(runKey(format, forState, asked)))
      .fold(if format.persisted then history.annotationForState(format, forState, asked) else sessionAnnotation(format, forState, asked))(
        running => FeedbackState.Running(running.value, running.since))
  }

  /** The annotation of a format the history does not record ([[AnnotationFormat.persisted]]) as this session generated it. */
  private def sessionAnnotation[A](format: AnnotationFormat[InteractionStateType, A], forState: InteractionStateType,
      request: AnnotationRequest): FeedbackState[A] =
    annotations.cacheCopy().get((forState, format, request)).flatMap(_.as(FeedbackSource.Annotation(format)))
      .fold(FeedbackState.NotRequested)(record => FeedbackState.Ended(record.outcome, record.time))

  /** The latest annotation of `format` that `request` asks for, as a view of `forState` shows it ([[LatestResult.after]]):
    * `forState`'s own where it has a value (completed, or the parts of a run so far), else the latest completed one of
    * any answer ([[FeedbackRecord.latestCompleted]], from the history or, for formats it does not record, from this
    * session), pending while `forState`'s is requested and outdated where `forState` has none. `None` while no answer
    * has a value, unlike an analysis' value-less [[LatestResult]]: there is nothing else to show then, and the view shows
    * `forState`'s own annotation, whose state already says whether it runs, failed or was not run.
    */
  def latestAnnotation[A](format: AnnotationFormat[InteractionStateType, A], forState: InteractionStateType,
      request: AnnotationRequest = AnnotationRequest.OfAnswer): Option[LatestResult[StateReference, A]] = {
    val asked = canonicalOf(format, forState, request)
    val answers = Option.when(format.concurrentRequests)((value: A) => format.answers(forState, value, asked))
    // Two sources for one rule, as for an answer's own annotation ([[getCurrentStateOfAnnotation]]): the history records
    // only persisted formats; the others ([[AnnotationFormat.persisted]]) live in this session alone.
    val earlier =
      if format.persisted then history.latestCompleted(format, answers)
      else FeedbackRecord.latestCompleted(annotations.cacheCopy().values.flatMap(_.as(FeedbackSource.Annotation(format))), answers)
    Some(LatestResult.after(earlier.flatMap(record => record.outcome.arrived.map(value => LatestResult(Some(value), record.state, Freshness.Current))),
      history.referenceOf(forState), FeedbackControl.ownResult(getCurrentStateOfAnnotation(format, forState, request)))).filter(_.value.nonEmpty)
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

  /** The one form of `request` for the annotation of `format` for `forState` ([[AnnotationFormat.canonical]]), the
    * answer's own annotation ([[AnnotationRequest.OfAnswer]]) as this session asks for it ([[WorkbookInteractionAnnotator.ownRequest]]).
    */
  private def canonicalOf[A](format: AnnotationFormat[InteractionStateType, A], forState: InteractionStateType,
      request: AnnotationRequest): AnnotationRequest =
    format.canonical(forState, if request == AnnotationRequest.OfAnswer then
      annotatorOf(format).fold(request)(_._1.ownRequest(target.execution)) else request)

  /** The shared request for the annotation of `format` for `forState`; the key's format is the record's source. */
  private def annotationOf[A](format: AnnotationFormat[InteractionStateType, A], forState: InteractionStateType,
      request: AnnotationRequest, force: Boolean): Future[FeedbackRecord[A]] =
    shared(annotations, (forState, format, canonicalOf(format, forState, request)))(FeedbackControl.Request(force, _))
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
          case FeedbackOutcome.Stopped(_) => Future.failed(SerializedException(s"The ${format.persistedName} annotation was stopped"))
          case FeedbackOutcome.Failed(failure, _) => Future.failed(failure.exception)
        }
      }(using ExecutionContext.parasitic)
  }

  /** The annotation of `format` for `forState` that answers `request` ([[getOrCalculateAnnotation]]). */
  private def annotation[A](format: AnnotationFormat[InteractionStateType, A], forState: InteractionStateType,
      request: AnnotationRequest, context: FeedbackControl.Request[FeedbackRecord[A]]): Future[FeedbackRecord[A]] =
    reuseOrRun(forState, history.recordedAnnotation(format, forState, Some(request)), context.computed, context.force)(annotatorOf(format) match {
      case None => Future.failed(SerializedException.failed(FailureCause.Unavailable, s"The interaction has no annotator of ${format.persistedName}"))
      case Some((annotator, runs)) =>
        // An annotation the history does not record is the session's before its run ends, so views show it at once.
        run(FeedbackSource.Annotation(format), s"${format.persistedName} annotation", forState, runs, runKey(format, forState, request),
          Some(format.empty(forState, request)), kept = record => annotations.informAboutResult((forState, format, request), record))(
          annotator.annotate(forState, request, target.execution, _))
    })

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
    currentAnswer.foreach(forState => annotatorOf(format).foreach((_, runs) => stop(runs, runKey(format, forState, canonicalOf(format, forState, request)))))

  // THE REQUEST PATH

  /** The runs of one kind of feedback while they go, by what each runs for: the parts that arrived and at most `limit`
    * at once of those that are `limited` (a producer's [[WorkbookInteractionAnnotator.maxConcurrentRuns]]).
    */
  private final class Runs[K, V](val append: (V, V) => V, val limit: Int, val limited: K => Boolean = (_: K) => true) {
    val parts: StreamedResults[K, Option[V]] = StreamedResults((sofar, part) => (sofar ++ part).reduceOption(append))
  }

  /** How to stop each running request, recording what it buffered. */
  private val stops = State(Map.empty[StreamedResults.Request, () => Unit])

  private def stop[K, V](runs: Runs[K, V], key: K): Unit =
    runs.parts.running(key).flatMap(running => stops.now().get(running.request)).foreach(_())

  /** The feedback of `forState` that `recorded` holds, else the one `computed` in this session (recorded again), unless
    * `rerun` or a forced request retries it ([[FeedbackOutcome.shouldRetry]]); otherwise what `run` generates.
    */
  private def reuseOrRun[V](forState: InteractionStateType, recorded: Option[FeedbackRecord[V]], computed: Option[FeedbackRecord[V]],
      force: Boolean, rerun: Boolean = false)(run: => Future[FeedbackRecord[V]]): Future[FeedbackRecord[V]] =
    reused(forState, recorded, computed).filterNot(record => rerun || force && record.outcome.shouldRetry).fold(run)(Future.successful)

  /** `recorded`, else `computed`, which is recorded again. */
  private def reused[V](forState: InteractionStateType, recorded: Option[FeedbackRecord[V]], computed: Option[FeedbackRecord[V]]): Option[FeedbackRecord[V]] =
    recorded.orElse(computed.map { record =>
      if recordedInHistory(record.source) then publishFor(forState)(_.addFeedback(record))
      record
    })

  /** Whether the history records feedback of `source`: all but annotations of formats that stay in the session
    * ([[AnnotationFormat.persisted]]).
    */
  private def recordedInHistory(source: FeedbackSource[?]): Boolean = source match {
    case FeedbackSource.Annotation(format) => format.persisted
    case _ => true
  }

  /** Runs feedback from `source` (`what`, in messages) for `forState`: stops a running request for the same `key` (another request that
    * the key does not tell apart) and the oldest ones beyond the producer's limit, records the request, buffers the parts
    * that `start`'s run sends, and records its end once: completed, failed with the parts so far, or stopped ([[stop]]);
    * feedback the history does not record goes to `kept` instead.
    * A result that `valid` rejects or a part that is missing is reported; such a result is recorded as failed.
    */
  private def run[K, V](source: FeedbackSource[V], what: String, forState: InteractionStateType, runs: Runs[K, V], key: K, initial: Option[V],
      valid: V => Boolean = (value: V) => !InteractionEntry.isMissing(value), kept: FeedbackRecord[V] => Unit = (_: FeedbackRecord[V]) => ())(
      start: (V => Unit) => FeedbackRun[V]): Future[FeedbackRecord[V]] = {
    val buffer = runs.parts
    stop(runs, key)
    // Making room: the oldest runs beyond the limit stop and are recorded as such.
    if runs.limited(key) then buffer.keys.toSeq.filter(runs.limited).flatMap(buffer.running(_)).sortBy(_.order).dropRight(runs.limit - 1)
      .flatMap(running => stops.now().get(running.request)).foreach(_())
    val requested = Instant.now()
    if recordedInHistory(source) then publishFor(forState)(_.addFeedbackRequest(source, forState, requested))
    val running = buffer.start(key, initial, requested)
    val result = Promise[FeedbackRecord[V]]()
    /** Claimed by the first of completion, failure and stop. */
    val outcome = Promise[Unit]()

    /** Records the outcome once. It holds no lock while it reads and updates the answer's states: their observers run
      * under their own locks, which may be on their way here (an answer change starting this request again).
      */
    def finish(ended: Option[V] => FeedbackOutcome[V]): Unit =
      if buffer.isRunning(key, running) && outcome.trySuccess(()) then {
        val record = FeedbackRecord(source, history.referenceOf(forState), ended(buffer.running(key).flatMap(_.value)), Instant.now())
        // Recorded before the buffer ends, so views never show the request without its parts.
        if recordedInHistory(source) then publishFor(forState)(_.addFeedback(record)) else kept(record)
        buffer.end(key, running)
        stops.update(_ - running.request)
        result.trySuccess(record)
      }

    // A part that cannot be added (the format's append rejects it) is reported and ignored; the run goes on.
    def addPart(part: V): Unit = Try {
      require(!InteractionEntry.isMissing(part), "The part is missing")
      buffer.add(key, running, Some(part))
    }.failed.foreach(error => target.logger.logExceptionWarn(s"Ignored a malformed part of the $what of ${interaction.keyForSerialization}", error))

    Try(start(addPart)) match {
      case Failure(error) => finish(parts => FeedbackOutcome.Failed(FeedbackFailure.of(error), parts))
      case Success(started) =>
        stops.update(_.updated(running.request, () => {
          finish(parts => FeedbackOutcome.Stopped(parts));
          started.cancel()
        }))
        started.result.onComplete {
          case Success(value) if !valid(value) =>
            val malformed = IllegalStateException(s"The $what completed without a valid result")
            target.logger.logExceptionWarn(s"Recorded the missing or malformed result of the $what of ${interaction.keyForSerialization} as failed", malformed)
            finish(parts => FeedbackOutcome.Failed(FeedbackFailure.of(malformed), parts))
          case Success(value) => finish(_ => FeedbackOutcome.Completed(value))
          // The run's parts have the source's value type.
          case Failure(FeedbackRun.Ended(part)) => finish(parts => FeedbackOutcome.Completed((parts ++ Some(part.asInstanceOf[V])).reduce(runs.append)))
          case Failure(error) => finish(parts => FeedbackOutcome.Failed(FeedbackFailure.of(error), parts))
        }(using ExecutionContext.parasitic)
    }
    result.future
  }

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
    * the request events it records) joins it ([[EvaDataCacheWithContext.loadWithContext]]). A replaced session starts
    * nothing.
    */
  private def shared[K, A](cache: EvaDataCacheWithContext[K, FeedbackControl.Request[A], A], key: K)(
      request: Option[A] => FeedbackControl.Request[A]): Future[A] =
    if !target.isCurrent then Future.failed(new CancellationException("Feedback session ended"))
    else cache.loadWithContext(key)(request)
}

object FeedbackControl {
  /** An answer's own annotation as [[LatestResult.after]] reads it: a value where one arrived (a completed one, or the
    * parts of a running, stopped or failed one, which the console shows as they are), pending while requested, and
    * otherwise none, with the reason: not run since the answer changed, or ended without any value.
    */
  private[control] def ownResult[A](state: FeedbackState[A]): Loadable[Either[MessageText, A]] = state match {
    case FeedbackState.NotRequested => Loadable.Ready(Left(Messages("OutdatedChanged")))
    case FeedbackState.Requested(_) | FeedbackState.Running(None, _) => Loadable.Pending
    case FeedbackState.Running(Some(partial), _) => Loadable.Ready(Right(partial))
    case FeedbackState.Ended(outcome, _) => Loadable.Ready(outcome.arrived.toRight(Messages("OutdatedNoResult")))
  }

  /** The context of a feedback request: whether it is forced (a forced grading, hints that retry errors, a forced
    * annotation) and the feedback computed for its key in this session.
    */
  private final case class Request[A](force: Boolean, computed: Option[A])

  /** Answers per interaction whose computed feedback is kept: drafts are unbounded, and the history records results. */
  val feedbackCacheCapacity: Int = 1024
}
