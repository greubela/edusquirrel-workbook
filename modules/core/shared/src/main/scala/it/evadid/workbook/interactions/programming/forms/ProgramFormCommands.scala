package it.evadid.workbook.interactions.programming.forms

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.MessageText
import it.evadid.core.datastructures.storage.{EvaDataCache, SyncCacheFunction}
import it.evadid.core.util.logging.derived.ConsoleLogger
import it.evadid.distribution.clients.{ExecutionClient, ExecutionClientPool}
import it.evadid.distribution.command.ExecutionCommandFactory
import it.evadid.vm.analysis.{FlowchartGutter, ProgramAnalysis}
import it.evadid.vm.blocks.snap.{SnapBlockDrawing, SnapBlockImage}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.execution.ProgramEntry
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.worker.WorkerCommands
import it.evadid.vm.worker.WorkerCommands.{ConversionAnalysisRequest, FlowchartRequest, ProgramAnalysisRequest}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{ShapeComparison, TurtleDrawingScenes, TurtleScene}
import upickle.default.ReadWriter

import scala.concurrent.{ExecutionContext, Future}

/** The jobs that bring a program into the forms views show ([[ProgramForms]]), beside the analyses of [[WorkerCommands]]. */
object ProgramFormCommands {
  /** A program to show in `language`: from its entry point ([[ShownCode.entry]]), or with `whole` all of it
    * ([[ShownCode.project]]).
    */
  final case class ShownCodeRequest(state: ProgrammingState, language: ProgrammingLanguage, whole: Boolean = false) derives ReadWriter

  /** A Snap project ([[ShownCode.Blocks]]) whose blocks to draw, labeled in `language`. */
  final case class BlockImageRequest(projectXml: String, language: HumanLanguage) derives ReadWriter

  /** A program whose drawing to show. */
  final case class DrawingRequest(state: ProgrammingState) derives ReadWriter

  /** A `drawing` to compare with `target`, as `comparison` says. */
  final case class DrawingComparisonRequest(drawing: TurtleGraphic, target: TurtleGraphic, comparison: ShapeComparison) derives ReadWriter

  lazy val shownCode = ExecutionCommandFactory[ShownCodeRequest, ShownCode]("worker.shownCode")

  /** The image of a project's blocks ([[SnapBlockDrawing.image]]). */
  lazy val blockImage = ExecutionCommandFactory[BlockImageRequest, SnapBlockImage]("worker.blockImage")

  /** The scene of what a program draws in its static run, or why there is none. */
  lazy val drawing = ExecutionCommandFactory[DrawingRequest, Either[MessageText, TurtleScene]]("worker.drawing")

  /** A drawing against its target ([[TurtleDrawingScenes.assess]]), or why it cannot be compared. */
  lazy val drawingComparison =
    ExecutionCommandFactory[DrawingComparisonRequest, Either[MessageText, TurtleDrawingScenes.Assessment]]("worker.drawingComparison")

  lazy val all: Seq[ExecutionCommandFactory[?, ?]] = Seq(shownCode, blockImage, drawing, drawingComparison)

  /** Runs every job of [[ProgramForms]] where it is asked: inside the worker, and on the page where there is none. The
    * forms of one program share its analysis, whose interpretation is the slow part.
    */
  def execution(using ExecutionContext): ExecutionClient = {
    val analyses = EvaDataCache[ProgramAnalysisRequest, ProgramAnalysis](ConsoleLogger("ProgramAnalyses"),
      SyncCacheFunction(request => ProgramAnalysis.of(request.state, request.entry)), capacity = Some(16))

    def analysis(state: ProgrammingState, entry: ProgramEntry = ProgramEntry.start): Future[ProgramAnalysis] =
      analyses.loadAsFuture(ProgramAnalysisRequest(state, entry))

    ExecutionClientPool(List(
      WorkerCommands.flowchart.toLocalExecutionClient((request: FlowchartRequest, _) =>
        Future(FlowchartGutter.of(request.language, request.source, request.dependencies))),
      WorkerCommands.programAnalysis.toLocalExecutionClient((request, _) => analysis(request.state, request.entry)),
      WorkerCommands.conversionAnalysis.toLocalExecutionClient((request: ConversionAnalysisRequest, _) =>
        Future(ProgrammingStateConverter.conversionAnalysis(request.state, request.targets, request.normalize))),
      shownCode.toLocalExecutionClient((request, _) => Future(
        if request.whole then ShownCode.project(request.state, request.language) else ShownCode.entry(request.state, request.language))),
      blockImage.toLocalExecutionClient((request, _) => Future(ProgrammingStateConverter.snapDocument(request.projectXml)
        .fold(failure => throw failure.unparsable(), SnapBlockDrawing.image(_, request.language)))),
      drawing.toLocalExecutionClient((request, _) => analysis(request.state).map(
        _.drawing.flatMap(commands => TurtleDrawingScenes.drawingScene(commands).left.map(_.text)))),
      drawingComparison.toLocalExecutionClient((request, _) =>
        Future(TurtleDrawingScenes.assess(request.drawing, request.target, request.comparison).left.map(_.text)))))
  }
}
