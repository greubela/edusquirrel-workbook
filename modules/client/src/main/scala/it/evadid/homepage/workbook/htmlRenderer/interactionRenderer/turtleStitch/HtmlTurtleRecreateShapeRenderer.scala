package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.{Element, Val}
import it.evadid.homepage.webElements.editor.code.EvaEditor.CodeView
import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import it.evadid.workbook.sync.UpdateImportance

import com.raquo.airstream.state.Var
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.state.StateHelper.StateBasedVar
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.HtmlButtonElement
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaEditorConfig
import it.evadid.homepage.webElements.editor.code.SnapEditor.SnapPreviewEditor
import it.evadid.homepage.webElements.editor.code.SnapEditor.SnapCodeEditorConfig
import it.evadid.homepage.workbook.htmlRenderer.DomElementCollection.DomElementSingle
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.{EditorWithSidePanel, GradingSidePanel, WorkbookEvaEditor}
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleRecreateShapeInteraction
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramAnalyzer
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment

case object HtmlTurtleRecreateShapeRenderer extends LineBasedRenderingFactory[TurtleRecreateShapeInteraction] {

  /** Editor side module replaying the drawing of the bound answer step by step. */
  private[homepage] def turtleStepsCard(fullInfo: FullInfo, source: com.raquo.laminar.api.L.Signal[it.evadid.workbook.interactions.programming.state.ProgrammingState],
      environment: ProgrammingEnvironment, analyzer: ProgramAnalyzer = ProgramAnalyzer.shared,
      frame: Seq[it.evadid.core.datastructures.geometry.Point[Double]] = Nil): ElementCard =
    ElementCard(fullInfo, InteractionEditorLabel.TurtleSteps("Title"),
      new it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps.TurtleStepPanel(source,
        id => fullInfo.signals.textSignal(id), environment, analyzer = analyzer, frame = frame).getDomElement())

  private def framePoints(target: it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGraphic) =
    scala.util.Try(target.renderMovements.flatMap(movement => Seq(movement.start, movement.end)).distinct).getOrElse(Nil)

  override protected def createRendering(fullInfo: FullInfo, workbookElement: TurtleRecreateShapeInteraction): AtomarLineRendering = {
    val boundVar = fullInfo.interactions.boundVar(workbookElement, UpdateImportance.MAJOR)

    val gradingReporter = fullInfo.reporters.reportersFor(workbookElement).grading
    val shapeGrader = workbookElement.gradingElements.collectFirst {
      case grader: it.evadid.workbook.interactions.programming.programmingExerciseTurtle.RecreateShapeGrader => grader
    }.getOrElse(throw IllegalArgumentException("A shape exercise needs its shape grader."))
    // Drawings and the shape comparison follow the answer itself, after a short pause in typing.
    val shapeGradingPreview = CompareShapePreview(fullInfo, boundVar.signal, shapeGrader.desiredResult, shapeGrader.comparisonPolicy, workbookElement.environment)

    val associatedInstruction = WorkbookEvaEditor.instruction(workbookElement.elementId,
      workbookElement.instructionText.getOrElse(InteractionEditorLabel.TurtleStitch("RecreateShapeInstruction")))

    def createShapeGradingCard: ElementCard = {
      ElementCard(fullInfo, InteractionEditorLabel.ProgrammingEditor("GradingPanel"),
        shapeGradingPreview.getDomElement())
    }

    def createCodePreview(): Element = CodeView.selectedProgram(boundVar.signal, fullInfo.homepage.programmingLanguage,
      Val(workbookElement.exerciseConfig.allowedEditorLanguages), workbookElement.environment,
      fullInfo.signals.textSignal(CodeView.tabsLabel), fullInfo.signals.currentLanguage)

    def createEditor(): HtmlAppElement = {


      val useConfig: SnapCodeEditorConfig = SnapCodeEditorConfig.forPalette(workbookElement.exerciseConfig.availablePalette)
      val evaEditor = WorkbookEvaEditor(fullInfo, workbookElement, boundVar,
        EvaEditorConfig(enabledLanguages = workbookElement.exerciseConfig.allowedEditorLanguages, snapConfig = useConfig))
      EditorWithSidePanel(evaEditor, GradingSidePanel(fullInfo, workbookElement, Some(associatedInstruction), gradingReporter,
        List(createShapeGradingCard, turtleStepsCard(fullInfo, boundVar.signal, workbookElement.environment, frame = framePoints(shapeGrader.desiredResult)))))
    }

    def openEditorButtonPressed(): Unit = {
      fullInfo.displayControl.setFullscreen(createEditor())
    }

    def createCards(): Seq[ElementCard] = {
      val buttonContent = HtmlButtonElement.withTextLabel(fullInfo, InteractionEditorLabel.Editor("OpenEditor"), event => openEditorButtonPressed())
      List(
        ElementCard(fullInfo, InteractionEditorLabel.Editor("OpenEditor"), buttonContent.getDomElement()),
        ElementCard(fullInfo, InteractionEditorLabel.ProgrammingEditor("Canvas"), createCodePreview()),
        createShapeGradingCard
      )
    }


    AtomarLineRendering.cardLine(fullInfo, workbookElement, createCards())
  }


}
