package it.evadid.workbook.interactions.programming.forms

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.MessageText
import it.evadid.core.datastructures.storage.{AsyncCacheFunction, EvaDataCache}
import it.evadid.core.util.logging.derived.ConsoleLogger
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.distribution.command.ExecutionCommandFactory
import it.evadid.vm.analysis.{FlowchartGutter, ProgramAnalysis}
import it.evadid.vm.blocks.snap.SnapBlockImage
import it.evadid.vm.conversion.ConversionAnalysis
import it.evadid.vm.execution.{ProgramEntry, ProgramRunRecord, ProgramRunRequest}
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.worker.WorkerCommands
import it.evadid.vm.worker.WorkerCommands.{ConversionAnalysisRequest, FlowchartRequest, ProgramAnalysisRequest}
import it.evadid.workbook.interactions.programming.ProgramRunAnnotator
import it.evadid.workbook.interactions.programming.forms.ProgramFormCommands.{BlockImageRequest, DrawingComparisonRequest, DrawingRequest, ShownCodeRequest}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{ShapeComparison, TurtleDrawingScenes, TurtleScene}

import scala.concurrent.{ExecutionContext, Future}

/** The one place to ask for what comes of a program: its code in a language, its blocks as an image, its drawing, its analysis, its flowchart, a
  * run of it, and a drawing against a target. Every answer is data and arrives asynchronously, and nothing is computed
  * before it is asked for. `worker` makes the forms ([[ProgramFormCommands.execution]]), so that reading, converting,
  * interpreting and comparing never block the page; [[run]] runs programs on `workers`. Equal requests share one job,
  * the latest results are kept and a failed job is tried again by the next request.
  *
  * What only a browser can make of a form (an interactive board) is the client's last step and
  * starts from these. The runs of an answer are its annotations, recorded in its history
  * ([[it.evadid.workbook.interactions.programming.ProgramRunAnnotator]]), and use the same workers.
  */
final class ProgramForms(worker: ExecutionClient, val workers: ProgramWorkers = ProgramWorkers())(using ExecutionContext) {
  private def kept[I, O](command: ExecutionCommandFactory[I, O], capacity: Int): EvaDataCache[I, O] =
    EvaDataCache(ConsoleLogger(s"ProgramForms(${command.name})"), AsyncCacheFunction((request: I) => command.sendCommandTo(worker, request).map(_.result)),
      capacity = Some(capacity))

  private val analyses = kept(WorkerCommands.programAnalysis, capacity = 32)
  private val conversions = kept(WorkerCommands.conversionAnalysis, capacity = 16)
  private val flowcharts = kept(WorkerCommands.flowchart, capacity = 16)
  private val codes = kept(ProgramFormCommands.shownCode, capacity = 64)
  private val blockImages = kept(ProgramFormCommands.blockImage, capacity = 64)
  private val drawings = kept(ProgramFormCommands.drawing, capacity = 32)
  private val comparisons = kept(ProgramFormCommands.drawingComparison, capacity = 32)
  private val runs = EvaDataCache[(ProgrammingState, ProgramRunRequest), ProgramRunRecord](ConsoleLogger("ProgramForms(run)"),
    AsyncCacheFunction((state, request) => ProgramRunAnnotator.result(state, request, this)), capacity = Some(64))

  /** What is known about `state` run from `entry` without running it dynamically; its library calls bind to its own
    * dependencies.
    */
  def analysis(state: ProgrammingState, entry: ProgramEntry = ProgramEntry.start): Future[ProgramAnalysis] =
    analyses.loadAsFuture(ProgramAnalysisRequest(state, entry))

  /** What converting the requested state to the requested languages does. */
  def conversion(request: ConversionAnalysisRequest): Future[ConversionAnalysis] = conversions.loadAsFuture(request)

  def flowchart(request: FlowchartRequest): Future[FlowchartGutter.Chart] = flowcharts.loadAsFuture(request)

  /** `state` as a view shows it in `language`: where it starts, or with `whole` all of it. */
  def code(state: ProgrammingState, language: ProgrammingLanguage, whole: Boolean = false): Future[ShownCode] =
    codes.loadAsFuture(ShownCodeRequest(state, language, whole))

  /** The blocks of Snap project `projectXml` ([[ShownCode.Blocks]]) as an image, labeled in `language`. */
  def blockImage(projectXml: String, language: HumanLanguage): Future[SnapBlockImage] =
    blockImages.loadAsFuture(BlockImageRequest(projectXml, language))

  /** What `state` draws from its start, or why it shows no drawing. */
  def drawing(state: ProgrammingState): Future[Either[MessageText, TurtleScene]] = drawings.loadAsFuture(DrawingRequest(state))

  /** What `state` draws from `entry` in its static run against `target`, or why it cannot be compared. */
  def comparison(state: ProgrammingState, entry: ProgramEntry, target: TurtleGraphic, comparison: ShapeComparison)
    : Future[Either[MessageText, TurtleDrawingScenes.Assessment]] =
    analysis(state, entry).flatMap(_.completedCommands.fold(reason => Future.successful(Left(reason)),
      commands => this.comparison(TurtleGraphic(commands), target, comparison)))

  /** `drawing` against `target`, as graders judge and previews show it, or why they cannot be compared. */
  def comparison(drawing: TurtleGraphic, target: TurtleGraphic, comparison: ShapeComparison)
    : Future[Either[MessageText, TurtleDrawingScenes.Assessment]] =
    comparisons.loadAsFuture(DrawingComparisonRequest(drawing, target, comparison))

  /** The record of `request`'s run of `state`, a program that is no answer, such as a sample solution or the program of a
    * find-the-line exercise ([[ProgramRunAnnotator.result]]). A run past its time is forgotten, so that the next
    * request tries it again.
    */
  def run(state: ProgrammingState, request: ProgramRunRequest): Future[ProgramRunRecord] =
    runs.loadAsFuture((state, request)).map { run =>
      if run.outcome.mayChange then runs.removeFromCache(Seq((state, request)))
      run
    }
}
