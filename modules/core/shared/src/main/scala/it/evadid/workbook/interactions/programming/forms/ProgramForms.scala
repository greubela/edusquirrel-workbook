package it.evadid.workbook.interactions.programming.forms

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.language.MessageText
import it.evadid.core.datastructures.storage.{AsyncCacheFunction, EvaDataCache}
import it.evadid.core.util.logging.derived.ConsoleLogger
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.distribution.command.ExecutionCommandFactory
import it.evadid.vm.analysis.{FlowchartGutter, ProgramAnalysis}
import it.evadid.vm.conversion.ConversionAnalysis
import it.evadid.vm.execution.ProgramEntry
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.worker.WorkerCommands
import it.evadid.vm.worker.WorkerCommands.{ConversionAnalysisRequest, FlowchartRequest, ProgramAnalysisRequest}
import it.evadid.workbook.interactions.programming.forms.ProgramFormCommands.{DrawingComparisonRequest, DrawingRequest, ShownCodeRequest}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{ShapeComparison, TurtleDrawingScenes, TurtleScene}

import scala.concurrent.{ExecutionContext, Future}

/** The one place to ask for a program in another form: its code in a language, its drawing, that drawing against a
  * target, its analysis or its flowchart. Every form is data and arrives asynchronously from `worker`
  * ([[ProgramFormCommands.execution]]), so that reading, converting and interpreting never block the page; nothing is
  * computed before it is asked for. Equal requests share one job, the latest results are kept and a failed job is
  * tried again by the next request.
  *
  * What only a browser can make of a form (Snap's image of blocks, an interactive board) is the client's last step and
  * starts from these. A run a grader judges or a history records is no form but an
  * [[it.evadid.workbook.abstractions.ExecutionContextInformation.run]].
  */
final class ProgramForms(worker: ExecutionClient)(using ExecutionContext) {
  private def kept[I, O](command: ExecutionCommandFactory[I, O], capacity: Int): EvaDataCache[I, O] =
    EvaDataCache(ConsoleLogger(s"ProgramForms(${command.name})"), AsyncCacheFunction((request: I) => command.sendCommandTo(worker, request).map(_.result)),
      capacity = Some(capacity))

  private val analyses = kept(WorkerCommands.programAnalysis, capacity = 32)
  private val conversions = kept(WorkerCommands.conversionAnalysis, capacity = 16)
  private val flowcharts = kept(WorkerCommands.flowchart, capacity = 16)
  private val codes = kept(ProgramFormCommands.shownCode, capacity = 64)
  private val drawings = kept(ProgramFormCommands.drawing, capacity = 32)
  private val comparisons = kept(ProgramFormCommands.drawingComparison, capacity = 32)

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

  /** What `state` draws from its start, or why it shows no drawing. */
  def drawing(state: ProgrammingState): Future[Either[MessageText, TurtleScene]] = drawings.loadAsFuture(DrawingRequest(state))

  /** What `state` draws from `entry` against `target`, as the graders compare it, or why it cannot be compared. */
  def comparison(state: ProgrammingState, entry: ProgramEntry, target: TurtleGraphic, comparison: ShapeComparison)
    : Future[Either[MessageText, TurtleDrawingScenes.Assessment]] =
    comparisons.loadAsFuture(DrawingComparisonRequest(state, entry, target, comparison))
}
