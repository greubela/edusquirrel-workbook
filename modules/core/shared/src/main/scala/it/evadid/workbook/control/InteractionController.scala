package it.evadid.workbook.control

import it.evadid.core.datastructures.state.State
import it.evadid.core.datastructures.state.observable.ObservableValue
import it.evadid.core.util.logging.Logger
import it.evadid.core.util.logging.derived.SyncLogger
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.sync.{SyncConnection, SyncContext, SyncInformationWithContext, UpdateImportance}
import it.evadid.workbook.sync.model.InteractionHistoryJson
import it.evadid.workbook.history.InteractionState.InteractionStateChange
import it.evadid.workbook.model.{InteractionEntry, InteractionInfo, InteractionScope}
import it.evadid.workbook.history.{AnswerNavigation, InteractionHistory, InteractionState}
import it.evadid.workbook.history.events.AnswerRestoredEvent
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.workbook.reports.InteractionSyncReport

import java.time.Instant
import scala.util.Try
import it.evadid.vm.state.ProgrammingState
import scala.concurrent.{ExecutionContext, Future}

/** Every change of the [[InteractionInfo]] held by `store`, and the feedback computed for it.
  *
  * Writes are pure transitions of the whole state. Reactions run once a change is observed: a changed answer is
  * graded by the graders that run automatically for it, and a changed history is stored by [[sync]] when `schedule`
  * runs the store, so changes made together (an answer and its grading starts) share one write. `idle` runs the
  * holding rule of the histories' contents ([[InteractionSync.showing]]).
  */
class InteractionController(store: State[InteractionInfo], schedule: (() => Unit) => Unit = run => run(),
    idle: (() => Unit) => Unit = run => run()) {
  private type AnyInteraction = WorkbookInteractionElement[? <: InteractionFormat]
  private type Control = FeedbackControl[? <: InteractionFormat]

  def info: InteractionInfo = store.now()

  /** Every new state of the answers, for views that follow them. */
  def changes: ObservableValue[InteractionInfo] = store.observable

  def logger: SyncLogger = info.connection.logger

  /** Storing, reading and resetting these answers in their destinations. */
  val sync: InteractionSync = new InteractionSync(store, schedule, idle)

  // OBSERVED CHANGES

  private val observed = State(store.now())

  /** Reactions to a change within one session; a new session starts without them. Annotations of the previous session
    * run on; their results are not recorded into the new session.
    */
  private def afterChange(previous: InteractionInfo, next: InteractionInfo): Unit =
    if previous.session == next.session then next.entries.foreach { (key, entry) =>
      // A reaction that fails is reported; it neither reaches the writer of the change nor stops the other reactions.
      previous.entries.get(key).filter(_ ne entry).foreach(before => Try(react(key, before, entry)).failed.foreach(error =>
        logger.logExceptionWarn(s"Skipped the reactions to the change of $key", error)))
    }

  private def react(key: String, before: InteractionEntry[? <: InteractionFormat], entry: InteractionEntry[? <: InteractionFormat]): Unit = {
    if before.history != entry.history then sync.requestStore(key)
    val current = entry.currentState
    if before.currentValue != current.value && entry.interaction.gradingElements.exists(_.shouldRunGrader(false, current.updateImportance)) then
      feedback(entry.interaction).gradeAutomatically()
    // Also when only the importance changed, as when typed text is committed; a known annotation is reused.
    // Runs of earlier answers continue: their annotation is recorded for when that answer returns.
    if before.currentState != current && entry.interaction.annotators.nonEmpty then
      feedback(entry.interaction).annotateAutomatically(current.updateImportance)
  }

  // READS

  def currentHistory[F <: InteractionFormat](interaction: WorkbookInteractionElement[F]): InteractionHistory[F] = info.historyOf(interaction)

  def currentState[F <: InteractionFormat](interaction: WorkbookInteractionElement[F]): InteractionState[InteractionFormat.State[F]] =
    info.currentStateOf(interaction)

  def currentValue[F <: InteractionFormat](interaction: WorkbookInteractionElement[F]): InteractionFormat.State[F] = info.currentValueOf(interaction)

  def report(interaction: AnyInteraction): InteractionSyncReport[SyncInformationWithContext] = info.reportOf(interaction)

  // TRANSITIONS

  /** Starts a new session with the default answers of `scope`; the previous state is returned. */
  def bind(scope: InteractionScope): InteractionInfo = {
    val previous = info
    store.set(InteractionInfo.create(scope))
    previous
  }

  /** The same answers with another connection. */
  def connect(connection: SyncConnection): Unit = store.update(_.connectedTo(connection))

  /** Follows the page to `scope`: the same context with the same interaction instances keeps its answers and, if
    * `reconnect`, takes the scope's connection; anything else starts a new session with default answers.
    */
  def follow(scope: InteractionScope, reconnect: Boolean): Unit = store.update { current =>
    if !current.holdsAnswersOf(scope) then InteractionInfo.create(scope)
    else if reconnect then current.connectedTo(scope.connection)
    else current
  }

  /** Changes the history of `interaction`; a history with an answer the exercise rejects is reported and not applied. */
  def updateHistory[F <: InteractionFormat](interaction: WorkbookInteractionElement[F])(
      transition: InteractionHistory[F] => InteractionHistory[F]): Unit =
    store.update(current => orUnchanged(current, interaction, current.withHistory(interaction)(transition)))

  /** Applies a transition result, or reports its failure and keeps `current`. */
  protected def orUnchanged(current: InteractionInfo, interaction: AnyInteraction, next: Try[InteractionInfo]): InteractionInfo =
    next.fold(error => {
      logger.logExceptionWarn(s"Ignored a change of ${interaction.keyForSerialization}", error)
      current
    }, identity)

  /** Rejects a missing answer before the exercise reads it, and an answer the exercise rejects. */
  private def validated[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], value: InteractionFormat.State[F]): Unit = {
    require(!InteractionEntry.isMissing(value), s"The answer of ${interaction.keyForSerialization} is missing")
    interaction.validateState(value)
  }

  /** Records a user's answer; a missing answer or one the exercise rejects fails at once and changes nothing. */
  def setStateFromUserInteraction[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], value: InteractionFormat.State[F],
      importance: UpdateImportance, timestamp: Instant = Instant.now()): Unit = {
    validated(interaction, value)
    store.update(current => orUnchanged(current, interaction, current.withAnswer(interaction, value, importance, timestamp)))
  }

  /** Records the answer `interaction` shows as the learner's while they gave none ([[InteractionHistory.latestGiven]]):
    * seeing it counts as giving it, as a slideshow's first slide counts as seen once shown.
    */
  def recordShownAnswer[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], importance: UpdateImportance,
      timestamp: Instant = Instant.now()): Unit =
    if currentHistory(interaction).latestGiven.isEmpty then setStateFromUserInteraction(interaction, currentValue(interaction), importance, timestamp)

  /** Starts every answer of the current scope over: each that is not at its exercise's default returns to it as the
    * history's reset ([[AnswerNavigation.reset]], a MINOR [[AnswerRestoredEvent]] without an origin, after its editors
    * committed what they hold), recorded in one change and stored like any other answer. An answer already at its
    * default records nothing. Histories keep everything before it; nothing is deleted.
    */
  def resetAllToDefaults(timestamp: Instant = Instant.now()): Unit = {
    info.entries.values.foreach(entry => requestCommit(entry.interaction))
    store.update(current => current.entries.values.foldLeft(current)((state, entry) =>
      orUnchanged(state, entry.interaction, entry.restoring(_.reset, timestamp).map((restored, _) => state.withEntry(restored)))))
  }

  /** Where `interaction`'s answer stands in its history and where the history buttons lead ([[AnswerNavigation]]). */
  def navigation[F <: InteractionFormat](interaction: WorkbookInteractionElement[F]): AnswerNavigation[InteractionFormat.State[F]] =
    info.navigationOf(interaction)

  /** Returns `interaction`'s answer to where `choose` leads in its history (reset, back, forward, latest), after its
    * editors committed what they hold ([[requestCommit]]). The restored answer's feedback is found by its reference;
    * graders and annotations that already ran for it are not run again.
    */
  def navigate[F <: InteractionFormat](interaction: WorkbookInteractionElement[F],
      choose: AnswerNavigation[InteractionFormat.State[F]] => Option[AnswerNavigation.Target],
      timestamp: Instant = Instant.now()): Unit = {
    requestCommit(interaction)
    store.update(current => orUnchanged(current, interaction, Try(current.entryOption(interaction).getOrElse(throw new IllegalArgumentException(
      s"${interaction.keyForSerialization} is not part of the answers"))).flatMap(_.restoring(choose, timestamp)).map((entry, _) => current.withEntry(entry))))
    // A restored answer whose content is not held is loaded at once; the shown answer follows when it arrives.
    if info.entryOption(interaction).exists(entry => entry.cache.pending.contains(entry.syncContext)) then
      sync.holdNow(interaction.keyForSerialization)
  }

  /** Records a user's change of the answer whose importance `relevance` decides; an unchanged answer is ignored. */
  def applyUserChange[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], value: InteractionFormat.State[F],
      relevance: InteractionStateChange[InteractionFormat.State[F]] => UpdateImportance): Unit = {
    validated(interaction, value)
    store.update(current => orUnchanged(current, interaction, current.withUserChange(interaction, value, relevance)))
  }

  /** A view of the answer for editors that do not use Airstream; writes are user changes of `importance`. */
  def answerState[F <: InteractionFormat](interaction: WorkbookInteractionElement[F], importance: UpdateImportance): State[InteractionFormat.State[F]] =
    State.fromStorage(() => currentValue(interaction), applyUserChange(interaction, _, _ => importance),
      transform => store.update(current => orUnchanged(current, interaction,
        current.withUserChange(interaction, transform(current.currentValueOf(interaction)), _ => importance))),
      store.observable.deriveValue(_.currentValueOf(interaction)))

  /** How often each interaction's editors were asked to commit what they hold uncommitted, by key ([[requestCommit]]). */
  private val commitRequests = State(Map.empty[String, Int])

  /** Asks the editors of `interaction`'s answer to commit what they hold uncommitted (a structure editor's drafts),
    * before an action that needs the committed answer, e.g. grading on request or running. Editors follow
    * [[commitRequestsOf]] and write their commit while this request is delivered, so the answer read afterwards is
    * committed; whether the answer changed.
    */
  def requestCommit[F <: InteractionFormat](interaction: WorkbookInteractionElement[F]): Boolean = {
    val before = currentValue(interaction)
    val key = interaction.keyForSerialization
    commitRequests.update(requests => requests.updated(key, requests.getOrElse(key, 0) + 1))
    currentValue(interaction) != before
  }

  /** The number of commits requested of `interaction`'s editors ([[requestCommit]]); each change is a request. */
  def commitRequestsOf(interaction: WorkbookInteractionElement[? <: InteractionFormat]): ObservableValue[Int] =
    commitRequests.observable.deriveValue(_.getOrElse(interaction.keyForSerialization, 0))

  /** Grades the current answer on request, after its editors committed what they hold ([[requestCommit]]). A commit
    * starts the automatic grading of the new answer; the forced grading follows it, as a forced request joining a
    * pending grading would not run the graders that run only on request.
    */
  def requestGrading[F <: InteractionFormat](interaction: WorkbookInteractionElement[F]): Future[?] =
    requestGrading(interaction, interaction.gradingElements)

  /** [[requestGrading]] forcing only `graders` of the interaction (a stage's, [[it.evadid.workbook.reports.GradedPart]]). */
  def requestGrading[F <: InteractionFormat](interaction: WorkbookInteractionElement[F],
      graders: Seq[WorkbookInteractionGrader[InteractionFormat.State[F], InteractionFormat.Grading[F]]]): Future[?] = {
    val control = feedback(interaction)
    if requestCommit(interaction) then
      control.getOrCalculateGrading().transformWith(_ => control.getOrCalculateGradingOf(graders, forceGrading = true))(using ExecutionContext.parasitic)
    else control.getOrCalculateGradingOf(graders, forceGrading = true)
  }

  /** Commits a TEMPORARY current answer as MAJOR, so strategies that skip TEMPORARY answers send it; a program held as an
    * editor's pseudo state is committed as its conversion (no saved answer is a pseudo state,
    * [[it.evadid.vm.state.ProgrammingState.settled]]).
    */
  def commitCurrentState[F <: InteractionFormat](interaction: WorkbookInteractionElement[F]): Unit =
    updateHistory(interaction)(history => history.latestAnswer.filter(_.updateImportance == UpdateImportance.TEMPORARY)
      .fold(history)(last => history.addState(InteractionState((last.value: Any) match {
        // The answer's format determines its type: a program stays a program.
        case program: ProgrammingState =>
          ProgrammingState.settled(program).asInstanceOf[InteractionFormat.State[F]]
        case _ => last.value
      }, UpdateImportance.MAJOR, Instant.now()))))

  /** Storage boundary for a stored record: it is merged unless it cannot be read as the interaction's format or
    * holds an answer the exercise rejects. Such a record is reported and discarded; the current history stays.
    */
  def restoreHistory[F <: InteractionFormat](logger: Logger, interaction: WorkbookInteractionElement[F], received: InteractionHistoryJson): Unit =
    store.update(restored(logger, _, interaction, received))

  /** Restores the saved histories of this state's workbook, whoever saved them; other workbooks' histories are
    * ignored, even where their interactions use the same keys.
    */
  def restoreHistories(logger: Logger, data: Map[SyncContext, InteractionHistoryJson]): Unit = store.update { current =>
    val own = data.collect { case (key, history) if key.scenarioId == current.usageContext.scenarioId => key.keyForSerialisation -> history }
    current.interactions.foldLeft(current)((state, interaction) =>
      own.get(interaction.keyForSerialization).fold(state)(restored(logger, state, interaction, _)))
  }

  private def restored[F <: InteractionFormat](logger: Logger, state: InteractionInfo, interaction: WorkbookInteractionElement[F],
                                                  received: InteractionHistoryJson): InteractionInfo =
    Try(require(!InteractionEntry.isMissing(received), "The record is missing"))
      .flatMap(_ => received.typedAs(interaction.interactionFormat).toRight(IllegalArgumentException(s"The record has the format ${received.format.persistedName}")).toTry)
      .map { history =>
        received.reportUnreadable(interaction.keyForSerialization, logger.logExceptionWarn)
        history
      }.flatMap(history => state.withHistory(interaction)(_.mergeWith(history))).fold(error => {
        logger.logExceptionWarn(s"Discarded the stored history of ${interaction.keyForSerialization}", error)
        state
      }, identity)

  // FEEDBACK

  /** Feedback computations of the current session, created on first use; a new session starts without them. */
  private val feedbacks = State(Map.empty[(InteractionInfo.Session, String), Control])

  /** The feedback of `interaction` in the current session. Requests for an interaction outside it fail. */
  def feedback[F <: InteractionFormat](interaction: WorkbookInteractionElement[F]): FeedbackControl[F] = feedbacks.synchronized {
    val session = info.session
    val key = (session, interaction.keyForSerialization)
    // Instance identity guarantees that the control has the interaction's format.
    feedbacks.now().get(key).filter(_.interaction eq interaction).map(_.asInstanceOf[FeedbackControl[F]]).getOrElse {
      val created = new FeedbackControl(feedbackTarget(interaction, session))
      feedbacks.update(all => all.filter((known, _) => known._1 == session).updated(key, created))
      created
    }
  }

  private def feedbackTarget[F <: InteractionFormat](element: WorkbookInteractionElement[F], session: InteractionInfo.Session): FeedbackTarget[F] =
    new FeedbackTarget[F] {
      val interaction: WorkbookInteractionElement[F] = element

      def isCurrent: Boolean = info.session == session && info.contains(interaction)

      def currentHistory: InteractionHistory[F] =
        if isCurrent then info.historyOf(interaction) else InteractionEntry.defaultHistory(interaction)

      def loadAll(): Future[Unit] = if isCurrent then sync.loadAll(interaction.keyForSerialization) else Future.unit

      def execution: ExecutionContextInformation = info.connection.execution

      def logger: Logger = info.connection.logger

      def publish(transition: InteractionHistory[F] => InteractionHistory[F]): Unit =
        store.update(current => if current.session != session then current else orUnchanged(current, interaction, current.withHistory(interaction)(transition)))
    }

  // Registered last: every member the reactions use is initialized.
  store.observable.addObserver { next =>
    val previous = observed.now()
    observed.set(next)
    afterChange(previous, next)
  }
}

object InteractionController {
  /** A controller over `store` that stores each change at once. */
  def apply(store: State[InteractionInfo]): InteractionController = new InteractionController(store)
}
