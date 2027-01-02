package it.evadid.workbook.interactions.programming.forms

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.language.MessageText
import it.evadid.core.datastructures.storage.{EvaDataCache, SyncCacheFunction}
import it.evadid.core.util.logging.derived.ConsoleLogger
import it.evadid.distribution.clients.{ExecutionClient, ExecutionClientPool}
import it.evadid.distribution.command.ExecutionCommandFactory
import it.evadid.vm.analysis.{FlowchartGutter, ProgramAnalysis}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.execution.ProgramRunRequest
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

  /** A program whose drawing in the run `run` asks for to show. */
  final case class DrawingRequest(state: ProgrammingState, run: ProgramRunRequest) derives ReadWriter

  /** A `drawing` to compare with `target`, as `comparison` says. */
  final case class DrawingComparisonRequest(drawing: TurtleGraphic, target: TurtleGraphic, comparison: ShapeComparison) derives ReadWriter

  lazy val shownCode = ExecutionCommandFactory[ShownCodeRequest, ShownCode]("worker.shownCode")

  /** The scene of what a program draws in its static run, or why there is none. */
  lazy val drawing = ExecutionCommandFactory[DrawingRequest, Either[MessageText, TurtleScene]]("worker.drawing")

  /** A drawing against its target ([[TurtleDrawingScenes.assess]]), or why it cannot be compared. */
  lazy val drawingComparison =
    ExecutionCommandFactory[DrawingComparisonRequest, Either[MessageText, TurtleDrawingScenes.Assessment]]("worker.drawingComparison")

  lazy val all: Seq[ExecutionCommandFactory[?, ?]] = Seq(shownCode, drawing, drawingComparison)

  /** Runs every job of [[ProgramForms]] where it is asked: inside the worker, and on the page where there is none. The
    * forms of one program share its analysis, whose interpretation is the slow part.
    */
  def execution(using ExecutionContext): ExecutionClient = {
    val analyses = EvaDataCache[ProgramAnalysisRequest, ProgramAnalysis](ConsoleLogger("ProgramAnalyses"),
      SyncCacheFunction(request => ProgramAnalysis.of(request.state, request.run)), capacity = Some(16))

    def analysis(state: ProgrammingState, run: ProgramRunRequest): Future[ProgramAnalysis] =
      analyses.loadAsFuture(ProgramAnalysisRequest(state, run))

    ExecutionClientPool(List(
      WorkerCommands.flowchart.toLocalExecutionClient((request: FlowchartRequest, _) =>
        Future(FlowchartGutter.of(request.language, request.source, request.dependencies))),
      WorkerCommands.programAnalysis.toLocalExecutionClient((request, _) => analysis(request.state, request.run)),
      WorkerCommands.conversionAnalysis.toLocalExecutionClient((request: ConversionAnalysisRequest, _) =>
        Future(ProgrammingStateConverter.conversionAnalysis(request.state, request.targets, request.normalize))),
      shownCode.toLocalExecutionClient((request, _) => Future(
        if request.whole then ShownCode.project(request.state, request.language) else ShownCode.entry(request.state, request.language))),
      drawing.toLocalExecutionClient((request, _) => analysis(request.state, request.run).map(
        _.drawing.flatMap(commands => TurtleDrawingScenes.drawingScene(commands).left.map(_.text)))),
      drawingComparison.toLocalExecutionClient((request, _) =>
        Future(TurtleDrawingScenes.assess(request.drawing, request.target, request.comparison).left.map(_.text)))))
  }
}
