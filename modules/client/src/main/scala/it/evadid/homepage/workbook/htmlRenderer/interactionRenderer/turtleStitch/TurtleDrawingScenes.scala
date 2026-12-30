package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch

import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleScene
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleScene.{LineResult, RenderedAngle, RenderedLine}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{TurtleDrawingPolicy, TurtleGradingLogic}
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGradingLogic.{CheckedDrawing, TurtleDrawingProblem}

/** The boards' scenes of turtle drawings. Limits, tolerance and verdict are core's ([[TurtleGradingLogic.assess]],
  * [[TurtleGradingLogic.checked]]); a drawing core rejects has no scene but the problem to show instead.
  */
object TurtleDrawingScenes {
  /** A comparison with its target as the graders judge it: `matches` is their verdict, `scene` shows it. */
  final case class Assessment(matches: Boolean, scene: TurtleScene)

  def assess(commands: Seq[TurtleCommand[Double]], target: TurtleGraphic, policy: TurtleDrawingPolicy)
  : Either[TurtleDrawingProblem, Assessment] =
    TurtleGradingLogic.assess(TurtleGraphic(commands), target, policy).map(comparison =>
      Assessment(comparison.verdict.isCorrect, TurtleScene.buildScene(comparison)))

  def targetScene(target: TurtleGraphic): Either[TurtleDrawingProblem, TurtleScene] =
    TurtleGradingLogic.checked(target).map(drawingScene)

  /** `target`'s drawn lines ([[TurtleGraphic.renderLines]], pen-up travel left out) with line `index` standing out, e.g.
    * the line whose statement a reader looks for.
    */
  def highlightedLineScene(target: TurtleGraphic, index: Int): Either[TurtleDrawingProblem, TurtleScene] =
    TurtleGradingLogic.checked(target).map(drawing =>
      TurtleScene(drawing.graphic.renderLines.zipWithIndex.map((line, lineIndex) =>
        RenderedLine(line.start, line.end, if lineIndex == index then LineResult.Current else LineResult.Neutral, jump = false)).toList,
        Nil, texts = drawing.graphic.renderLabels))

  def drawingScene(commands: Seq[TurtleCommand[Double]]): Either[TurtleDrawingProblem, TurtleScene] =
    targetScene(TurtleGraphic(commands))

  private def drawingScene(drawing: CheckedDrawing): TurtleScene = {
    val angles = drawing.graphic.renderAngles.flatMap { angle =>
      for {
        before <- drawing.lineIndexes.get(angle.lineBefore)
        after <- drawing.lineIndexes.get(angle.lineAfter)
      } yield RenderedAngle(angle.vertex, angle.fromHeading, angle.degrees, before, after)
    }.toList
    TurtleScene(drawing.lines.map(line => RenderedLine(line.from, line.to, LineResult.Neutral, jump = false)).toList, angles,
      texts = drawing.graphic.renderLabels)
  }
}
