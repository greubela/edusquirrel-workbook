package it.evadid.workbook.interactions.programming.forms

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.language.MessageText
import it.evadid.distribution.clients.{ExecutionClient, ExecutionClientChain}
import it.evadid.distribution.command.ExecutionCommandFactory
import it.evadid.vm.analysis.{FlowchartGutter, ProgramAnalysis}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.worker.WorkerCommands
import it.evadid.vm.worker.WorkerCommands.{ConversionAnalysisRequest, FlowchartRequest}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{ShapeComparison, TurtleDrawingScenes, TurtleScene}
import upickle.default.ReadWriter

import scala.concurrent.{ExecutionContext, Future}

/** The jobs that bring a program into the forms views show ([[ProgramForms]]), beside the analyses of [[WorkerCommands]]. */
object ProgramFormCommands {
  /** A program to show in `language`: from its entry point ([[ShownCode.entry]]), or with `whole` all of it
    * ([[ShownCode.project]]).
    */
  final case class ShownCodeRequest(state: ProgrammingState, language: ProgrammingLanguage, whole: Boolean = false) derives ReadWriter

  /** A `drawing` to show, what a program drew in its analysis ([[ProgramForms.drawing]]). */
  final case class DrawingRequest(drawing: TurtleGraphic) derives ReadWriter

  /** A `drawing` to compare with `target`, as `comparison` says. */
  final case class DrawingComparisonRequest(drawing: TurtleGraphic, target: TurtleGraphic, comparison: ShapeComparison) derives ReadWriter

  lazy val shownCode = ExecutionCommandFactory[ShownCodeRequest, ShownCode]("worker.shownCode")

  /** The scene of a drawing, or why it cannot be shown. */
  lazy val drawing = ExecutionCommandFactory[DrawingRequest, Either[MessageText, TurtleScene]]("worker.drawing")

  /** A drawing against its target ([[TurtleDrawingScenes.assess]]), or why it cannot be compared. */
  lazy val drawingComparison =
    ExecutionCommandFactory[DrawingComparisonRequest, Either[MessageText, TurtleDrawingScenes.Assessment]]("worker.drawingComparison")

  lazy val all: Seq[ExecutionCommandFactory[?, ?]] = Seq(shownCode, drawing, drawingComparison)

  /** Runs every job of [[ProgramForms]] where it is asked: inside the workers, and on the page where none answers. Each
    * job stands alone and keeps nothing: [[ProgramForms]] keeps the results, and the forms of one program share its
    * analysis there, as a worker that made it need not make the next form.
    */
  def execution(using ExecutionContext): ExecutionClient =
    ExecutionClientChain(List(
      WorkerCommands.flowchart.toLocalExecutionClient((request: FlowchartRequest, _) =>
        Future(FlowchartGutter.of(request.language, request.source, request.dependencies))),
      WorkerCommands.programAnalysis.toLocalExecutionClient((request, _) => Future(ProgramAnalysis.of(request.state, request.entry))),
      WorkerCommands.conversionAnalysis.toLocalExecutionClient((request: ConversionAnalysisRequest, _) =>
        Future(ProgrammingStateConverter.conversionAnalysis(request.state, request.targets, request.normalize))),
      shownCode.toLocalExecutionClient((request, _) => Future(
        if request.whole then ShownCode.project(request.state, request.language) else ShownCode.entry(request.state, request.language))),
      drawing.toLocalExecutionClient((request, _) => Future(TurtleDrawingScenes.targetScene(request.drawing).left.map(_.text))),
      drawingComparison.toLocalExecutionClient((request, _) =>
        Future(TurtleDrawingScenes.assess(request.drawing, request.target, request.comparison).left.map(_.text)))))
}
