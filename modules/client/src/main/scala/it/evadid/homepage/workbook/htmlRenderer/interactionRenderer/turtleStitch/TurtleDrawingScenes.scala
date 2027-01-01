package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch

import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleScene
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleScene.{LineResult, RenderedAngle, RenderedLine}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{ShapeComparison, TurtleGradingLogic}
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGradingLogic.{CheckedDrawing, TurtleDrawingProblem}

/** The boards' scenes of turtle drawings. Limits, tolerance and verdict are core's ([[TurtleGradingLogic.assess]],
  * [[TurtleGradingLogic.checked]]); a drawing core rejects has no scene but the problem to show instead.
  */
object TurtleDrawingScenes {
  /** A comparison with its target as the graders judge it: `matches` is their verdict, `scene` shows it. `ownColors`
    * shows the same drawing over the target in the colors its program drew it in, where that set any but ink.
    */
  final case class Assessment(matches: Boolean, scene: TurtleScene, ownColors: Option[TurtleScene])

  def assess(commands: Seq[TurtleCommand[Double]], target: TurtleGraphic, comparison: ShapeComparison)
  : Either[TurtleDrawingProblem, Assessment] =
    for {
      compared <- TurtleGradingLogic.assess(TurtleGraphic(commands), target, comparison)
      drawing <- TurtleGradingLogic.checked(compared.actual)
    } yield {
      val scene = TurtleScene.buildScene(compared)
      val own = drawingScene(drawing)
      // The comparison's lines stay in view, so that both scenes show the drawing in the same place.
      Assessment(compared.verdict.isCorrect, scene, Option.when((own.lines.map(_.color) ++ own.texts.map(_.color)).exists(TurtleScene.penColor(_).nonEmpty))(
        own.copy(template = scene.template, frame = scene.lines.flatMap(line => Seq(line.start, line.end)))))
    }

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
    TurtleScene(drawing.drawn.map(line => RenderedLine(line.start, line.end, LineResult.Neutral, jump = false, line.color)).toList, angles,
      texts = drawing.graphic.renderLabels)
  }
}
