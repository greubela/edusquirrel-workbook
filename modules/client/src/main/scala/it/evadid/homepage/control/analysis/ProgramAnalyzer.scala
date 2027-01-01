package it.evadid.homepage.control.analysis

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.state.{LatestResult, Loadable, LoadableSignals}
import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.worker.WorkerCommands
import it.evadid.homepage.control.singletons.PageWorkers
import it.evadid.distribution.clients.SharedWorkerExecutionClient
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.conversion.ConversionAnalysis
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.execution.ProgramRunRequest

import scala.concurrent.Future
import scala.concurrent.duration.*
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** Static analyses of programming states, computed asynchronously in the page's shared analysis worker, so parsing,
  * converting and the bounded BeExpression interpreter never block the page: the [[ProgramAnalysis]] (console,
  * previews, warnings) and the [[ConversionAnalysis]] (Eva's language tabs, the structure editors' notes). Results
  * are shared by all consumers and remembered per request.
  */
final class ProgramAnalyzer(worker: SharedWorkerExecutionClient) {

  private val results = SharedWorkerCache(WorkerCommands.programAnalysis, identity[WorkerCommands.ProgramAnalysisRequest], worker)
  private val conversions = SharedWorkerCache(WorkerCommands.conversionAnalysis, identity[WorkerCommands.ConversionAnalysisRequest], worker,
    capacity = 16)

  /** The analysis of `state` run as `run` asks, whose library calls bind to its own dependencies. */
  def analyse(state: ProgrammingState, run: ProgramRunRequest = ProgramRunRequest()): Future[ProgramAnalysis] =
    results.loadAsFuture(WorkerCommands.ProgramAnalysisRequest(state, run))

  /** The analysis of `source`'s current state run as `run` asks; a result for an earlier state is never shown. */
  def statusOf(source: Signal[ProgrammingState], run: ProgramRunRequest = ProgramRunRequest()): Signal[Loadable[ProgramAnalysis]] =
    LoadableSignals.latestOf(source)(analyse(_, run))

  /** The latest result `view` reads from the analysis of `source`'s state run as `run` asks
    * ([[LoadableSignals.latestResultOf]]): the current state's once analysed, else the last earlier one, pending or
    * outdated with the reason `view` gives (`Left`). Analysis starts once `source` has rested for `debounceMillis`.
    */
  def latestOf[A](source: Signal[ProgrammingState], run: ProgramRunRequest = ProgramRunRequest(), debounceMillis: Int = 0)
    (view: ProgramAnalysis => Either[MessageText, A]): Signal[LatestResult[ProgrammingState, A]] =
    LoadableSignals.latestResultOf(source, debounceMillis)(analyse(_, run).map(view))

  /** What converting the requested state to the requested languages does
    * ([[it.evadid.vm.conversion.ProgrammingStateConverter.conversionAnalysis]]); a result for an earlier request is
    * never shown.
    */
  def conversionStatusOf(requests: Signal[WorkerCommands.ConversionAnalysisRequest]): Signal[Loadable[ConversionAnalysis]] =
    LoadableSignals.latestOf(requests)(conversions.loadAsFuture(_))
}

object ProgramAnalyzer {
  lazy val shared: ProgramAnalyzer = ProgramAnalyzer(PageWorkers.analysis)

  /** How long an answer rests before previews analyse or run it ([[latestOf]], [[it.evadid.homepage.webElements.editor.code.eva.program.PreviewRuns]]).
    * Short: answers already change only after a pause in typing
    * ([[it.evadid.homepage.webElements.editor.commits.DraftCommits.commitDelayMillis]]), so waiting longer only delays the
    * drawing; the delay still merges changes that follow each other closely into one.
    */
  val restingDelay: FiniteDuration = 200.millis
}
