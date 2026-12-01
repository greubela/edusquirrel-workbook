package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic

import it.evadid.workbook.interactions.programming.state.ProgrammingState
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.vectorShapes.renderer.{SvgLaminarRenderer, VmToSvg}
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaEditorConfig
import it.evadid.homepage.webElements.editor.code.SnapEditor.SnapCodeEditorConfig
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch.StaticTurtleDrawing
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.ProgrammingExerciseLine
import it.evadid.util.logging.Logger
import it.evadid.util.logging.derived.PrintToStdLogger
import it.evadid.workbook.abstractions.{InteractionEditorLabel, WorkbookLabel}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingExercise

import scala.util.Try

/** A free programming exercise: the shared programming line with the answer's turtle drawing. */
case object HtmlProgrammingExerciseRenderer extends LineBasedRenderingFactory[ProgrammingExercise] {

  override protected def createRendering(fullInfo: FullInfo, element: ProgrammingExercise): AtomarLineRendering = {
    val answer = fullInfo.interactions.boundVar(element, ProgrammingState.importance)

    // Static preview based on the custom display engine (not working yet, for test purposes).
    val shapeLogger = Logger.withNameAndPrefixes(Some("HtmlProgrammingExerciseRenderer::ShapeRenderingLogger"), PrintToStdLogger.printEverything)
    val staticRendering = ElementCard(fullInfo, InteractionEditorLabel.ProgrammingEditor("StaticPreview"),
      Try(SvgLaminarRenderer.render(shapeLogger, VmToSvg.renderBeExpression(shapeLogger, answer.now().inEnvironment(element.environment).expression.expression)))
        .getOrElse(div(child.text <-- fullInfo.signals.textSignal(WorkbookLabel.GradingStatus("Error")))))

    // Drawings are static: the worker derives them from the shared BeExpression for every language.
    val runCard = ElementCard(fullInfo, InteractionEditorLabel.ProgrammingEditor("TurtleOutput"),
      StaticTurtleDrawing(answer.signal, element.environment).getDomElement())

    ProgrammingExerciseLine(fullInfo, element, answer, EvaEditorConfig(snapConfig = SnapCodeEditorConfig.forPalette(element.editorPalette)),
      overviewCards = List(staticRendering, runCard))
  }
}
