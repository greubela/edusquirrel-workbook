package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch

import com.raquo.laminar.api.L.Signal
import it.evadid.core.datastructures.geometry.Point
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaEditorConfig
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramAnalyzer
import it.evadid.homepage.webElements.editor.code.SnapEditor.SnapCodeEditorConfig
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps.TurtleStepPanel
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.ProgrammingExerciseLine
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{RecreateShapeGrader, TurtleGraphic, TurtleRecreateShapeInteraction}
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.workbook.sync.UpdateImportance

/** A turtle drawing to recreate: the shared programming line with the comparison of the answer's drawing and the
  * target, and in the editor also a step-by-step replay of the drawing.
  */
case object HtmlTurtleRecreateShapeRenderer extends LineBasedRenderingFactory[TurtleRecreateShapeInteraction] {

  /** Editor side module replaying the drawing of the bound answer step by step. */
  private[homepage] def turtleStepsCard(fullInfo: FullInfo, source: Signal[ProgrammingState], environment: ProgrammingEnvironment,
      analyzer: ProgramAnalyzer = ProgramAnalyzer.shared, frame: Seq[Point[Double]] = Nil): ElementCard =
    ElementCard(fullInfo, InteractionEditorLabel.TurtleSteps("Title"),
      new TurtleStepPanel(source, id => fullInfo.signals.textSignal(id), environment, analyzer = analyzer, frame = frame).getDomElement(),
      icon = Some(UiIcon.Steps))

  private def framePoints(target: TurtleGraphic) =
    scala.util.Try(target.renderMovements.flatMap(movement => Seq(movement.start, movement.end)).distinct).getOrElse(Nil)

  override protected def createRendering(fullInfo: FullInfo, element: TurtleRecreateShapeInteraction): AtomarLineRendering = {
    val answer = fullInfo.interactions.boundVar(element, UpdateImportance.MAJOR)
    val shapeGrader = element.gradingElements.collectFirst { case grader: RecreateShapeGrader => grader }
      .getOrElse(throw IllegalArgumentException("A shape exercise needs its shape grader."))
    // Drawings and the shape comparison follow the answer itself, after a short pause in typing.
    def shapeCard = ElementCard(fullInfo, InteractionEditorLabel.ProgrammingEditor("GradingPanel"),
      CompareShapePreview(fullInfo, answer.signal, shapeGrader.desiredResult, shapeGrader.comparisonPolicy, element.environment).getDomElement(),
      icon = Some(UiIcon.Compare))

    ProgrammingExerciseLine(fullInfo, element, answer,
      EvaEditorConfig(enabledLanguages = element.exerciseConfig.allowedEditorLanguages,
        snapConfig = SnapCodeEditorConfig.forPalette(element.exerciseConfig.availablePalette)),
      Some(element.instructionText.getOrElse(InteractionEditorLabel.TurtleStitch("RecreateShapeInstruction"))),
      overviewCards = List(shapeCard),
      sideCards = () => List(shapeCard, turtleStepsCard(fullInfo, answer.signal, element.environment, frame = framePoints(shapeGrader.desiredResult))))
  }
}
