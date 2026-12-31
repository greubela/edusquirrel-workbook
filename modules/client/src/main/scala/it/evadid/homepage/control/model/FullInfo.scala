package it.evadid.homepage.control.model

import it.evadid.workbook.model.InteractionInfo

import it.evadid.workbook.model.InteractionScope


import it.evadid.workbook.interactions.gpt.LlmConfiguration
import it.evadid.workbook.session.user.{LearnedAction, User}
import com.raquo.laminar.api.L.*
import com.raquo.airstream.ownership.ManualOwner
import it.evadid.homepage.control.info.interaction.InteractionReporterRegistry
import it.evadid.core.datastructures.language.LanguageTexts
import it.evadid.core.datastructures.state.observable.ObservableValue
import it.evadid.core.datastructures.state.StateHelper.RichSignal
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.homepage.control.change.*
import it.evadid.homepage.control.info.*
import it.evadid.homepage.control.singletons.{HomepageDefaults, PageWorkers}
import it.evadid.core.datastructures.state.State
import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.sync.SyncConnection
import it.evadid.workbook.abstractions.{ExecutionContextInformation, ExecutionWorker}

import scala.util.control.NonFatal
import scala.concurrent.{ExecutionContext, Future}
import it.evadid.homepage.control.analysis.ProgramAnalyzer
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.execution.{ProgramEngine, ProgramRunRecord, ProgramRunRequest}
import it.evadid.workbook.interactions.programming.ProgramRunAnnotator
import it.evadid.workbook.interactions.network.{NetworkDataset, NetworkImages}
import it.evadid.core.util.browser.FetchFromRemote
import it.evadid.core.util.error.{FailureCause, SerializedException}
import it.evadid.core.datastructures.storage.{AsyncCacheFunction, EvaDataCache}
import it.evadid.core.util.logging.derived.ConsoleLogger
import it.evadid.homepage.webElements.editor.commits.DraftCommits
import it.evadid.homepage.webElements.basic.IdleTask
import scala.concurrent.duration.FiniteDuration


/** Page state and the controls derived from it. Each member only uses those declared above it, so the controls are
  * built in one order without lazy cycles. Long-lived observers belong to `owner`; `release()` ends them. The controls
  * log to `loggerSystemInfo`, the page's loggers unless a test records them.
  */
final class FullInfo(private[control] val defaultInfo: HomepageInfo, val loggerSystemInfo: HomepageLoggerInfo = HomepageLoggerInfo.singleton) {

  private[homepage] val owner: ManualOwner = new ManualOwner

  /** Ends every long-lived observer of this page state, e.g. after a test. */
  def release(): Unit = owner.killSubscriptions()

  val defaults: HomepageDefaults = HomepageDefaults()

  /** The workers that execute this page state's feedback. */
  val workers: PageWorkers = PageWorkers()

  /** Every change of the page state goes through this control. */
  val homepage: HomepageControl = HomepageControl(Var(defaultInfo), loggerSystemInfo.contentControlLogger)

  def homepageInfoNow(): HomepageInfo = homepage.now()

  /* INFO */

  val signals: HomepageSignalInfo = HomepageSignalInfo(this)

  val current: HomepageCurrentInfo = HomepageCurrentInfo(this)

  private val languageTextsObservable = signals.texts.toObservableValue(using owner)

  private def backendToken = homepageInfoNow().userInfo.flatMap(_.credentials.signedBackendToken)

  /** The backend executor with the current user's credentials. */
  def backendExecutor: ExecutionClient = defaults.backendExecutorWithCredentials(backendToken)

  /* CONTROLS */

  val displayControl: DisplayControl = DisplayControl(this)

  val contentControl: HomepageContentControl = HomepageContentControl(this, loggerSystemInfo.contentStorageLogger, loggerSystemInfo.fileDataStorageLogger)

  val workbookNavigationControl: WorkbookNavigationControl = new WorkbookNavigationControl(this)

  val userSessionControl: UserSessionControl = new UserSessionControl(this)

  /** The signed-in account's workbook shares and its class overview reads. */
  val workbookShares: WorkbookShareControl = new WorkbookShareControl(this)

  /** Runs `run` in a later task, so that what the current task does together is handled together: the answers' stores
    * and the local store's requests.
    */
  val afterCurrentTask: (() => Unit) => Unit = run => {
    scala.scalajs.js.timers.setTimeout(0)(run());
    ()
  }

  /** Every change of the answers goes through this control; it starts with the default answers of `defaultInfo`. */
  val interactions: InteractionController = {
    val controller = new InteractionController(State(InteractionInfo.empty(defaultInfo.toContext)), afterCurrentTask, IdleTask(_))
    controller.bind(scopeFor(defaultInfo))
    controller
  }

  /* A hidden page may be closed without running another task: pending stores would never start and buffered
   * destinations never send. So when the page is hidden or left, both happen at once. The listeners sit on the
   * window: `visibilitychange` is fired at the document and bubbles to the window, so in the same dispatch they
   * follow the editors, which commit their drafts at the document ([[DraftCommits]]).
   */
  windowEvents(_ => DraftCommits.visibilityChange).filter(_ => org.scalajs.dom.document.hidden)
    .foreach(_ => interactions.sync.sendPending())(using owner)
  windowEvents(_.onPageHide).foreach(_ => interactions.sync.sendPending())(using owner)

  /** Changes of user, credentials and workbook, which concern both the page and its answers. */
  val state: HomepageState = HomepageState(homepage, interactions, scopeFor)

  // The exercises of the shown section are in view: their histories keep more of their contents (HistoryHolding).
  signals.activeSection.foreach(section =>
    interactions.sync.showing(section.toSeq.flatMap(_.allInteractionsInThisInstance).map(_.keyForSerialization).toSet))(using owner)

  /** A check the user asked for teaches them where checks are ([[LearnedAction.Checked]]). */
  val reporters: InteractionReporterRegistry = InteractionReporterRegistry(signals.workbook, interactions, () =>
    state.learn(LearnedAction.Checked).failed.foreach(error =>
      loggerSystemInfo.contentControlLogger.logExceptionWarn("Could not record that the user checked an answer", error))(using ExecutionContext.global),
    owner)

  /** What `info` binds: its sync context, the interactions of its workbook, and its user's destinations with their
    * credentials and feedback execution.
    */
  def scopeFor(info: HomepageInfo): InteractionScope = InteractionScope(info.toContext,
    info.workbookInfo.toSeq.flatMap(_.loadedWorkbook.allContainedInteractionsById.values),
    SyncConnection(info.syncDestinations(this).distinct, executionContextFor(info), loggerSystemInfo.syncControlLogger))

  /** Feedback execution for the current user. */
  def workbookContextInformation: ExecutionContextInformation = executionContextFor(homepageInfoNow())

  /** The page's runs of programs that are no answer (sample solutions, find-the-line programs), shared by all who read
    * them ([[ExecutionContextInformation.run]]); run in the current user's context. Bounded, as drafts are unbounded;
    * a run past its time is forgotten, so that the next request tries it again.
    */
  private lazy val programRuns = EvaDataCache[(ProgrammingState, ProgramRunRequest), ProgramRunRecord](ConsoleLogger("ProgramRuns"),
    AsyncCacheFunction((state, request) => ProgramRunAnnotator.result(state, request, workbookContextInformation)), capacity = Some(64))

  /** The network trainer's data sets, loaded from the site's resources, shared by editors and graders. */
  private lazy val networkImages = EvaDataCache[NetworkDataset, NetworkImages](ConsoleLogger("NetworkImages"), AsyncCacheFunction(dataset => {
    given ExecutionContext = ExecutionContext.global

    contentControl.fetchFromRemote.fetchBytes(FetchFromRemote.resourceUrl(dataset.resourcePath)).flatMap(NetworkImages.load)
      .flatMap(_.fold(reason => Future.failed(SerializedException.failed(FailureCause.Unreadable, reason)), Future.successful))
  }))

  /** Feedback execution with `info`'s credentials; the language selection is read when feedback runs. */
  def executionContextFor(info: HomepageInfo): ExecutionContextInformation = {
    val token = info.userInfo.flatMap(_.credentials.signedBackendToken)
    new ExecutionContextInformation() {
      override val llmConfiguration: Option[LlmConfiguration] = info.userInfo.flatMap(_.credentials.llmApiConfig)

      override val user: Option[User] = info.userInfo.map(_.user)

      override lazy val executor: ExecutionClient = ExecutionClient(workers.execution.toList :+ defaults.backendExecutorWithCredentials(token))

      override val languageTexts: Option[ObservableValue[LanguageTexts]] = Some(languageTextsObservable)

      override def futureExecutionContext: ExecutionContext = ExecutionContext.global

      /** The engine the user's setting prefers for their own runs, read when a run is requested. */
      override def preferredEngine: ProgramEngine = homepage.structureEditorConfig.now().runner

      override def run(state: ProgrammingState, request: ProgramRunRequest): Future[ProgramRunRecord] =
        programRuns.loadAsFuture((state, request))(using futureExecutionContext).map { run =>
          if run.outcome.mayChange then programRuns.removeFromCache(Seq((state, request)))
          run
        }(using futureExecutionContext)

      override def networkImages(dataset: NetworkDataset): Future[NetworkImages] =
        FullInfo.this.networkImages.loadAsFuture(dataset)(using futureExecutionContext)

      /** A new workbook worker whose requests may take `timeout`, where the environment has workers. */
      override def isolatedExecution(timeout: FiniteDuration): Option[ExecutionWorker] = workers.isolated(timeout)

      /** The analysis the page's analysis worker shares with the editors and previews; computed here where no worker
        * answers (no `Worker` in the environment, a failed worker), as the result is the same.
        */
      override def analysis(state: ProgrammingState): Future[ProgramAnalysis] =
        ProgramAnalyzer.shared.analyse(state).recoverWith { case NonFatal(_) => super.analysis(state) }(using futureExecutionContext)
    }
  }
}
