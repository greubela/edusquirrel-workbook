package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.SnapLanguage
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.code.eva.{CodeView, EvaEditorConfig, EvaProjectControls}
import it.evadid.homepage.webElements.editor.code.snap.SnapCodeEditorConfig
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.*
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.WorkbookContentPreview
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.{ExerciseLinkButton, WorkbookEvaEditor}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleStitchRecreateShapeInteractionLegacy
import it.evadid.workbook.sync.UpdateImportance

/** A design made in TurtleStitch, outside the workbook, as the line of a programming exercise shows it: the program card
  * (the uploaded project above the line's bar with its download and upload, [[EvaProjectControls.lineTransfers]]) and
  * the uploaded drawing. There is no target, no editor and nothing grades the upload.
  */
object HtmlTurtleStitchRecreateShapeRendererLegacy extends LineBasedRenderingFactory[TurtleStitchRecreateShapeInteractionLegacy] {
  /** Projects come from TurtleStitch and go back to it, so they travel as Snap projects. */
  private val config = EvaEditorConfig(enabledLanguages = Seq(SnapLanguage))

  override protected def createRendering(fullInfo: FullInfo, element: TurtleStitchRecreateShapeInteractionLegacy): AtomarLineRendering = {
    val answer = fullInfo.interactions.boundVar(element, UpdateImportance.MAJOR)
    val uploaded = answer.signal.map(state => Option.when(state != element.defaultValue)(ProgrammingState.readable(state)))
    AtomarLineRendering.cardLine(fullInfo, element, List(programCard(fullInfo, element, answer, uploaded),
      drawingCard(fullInfo, element, uploaded)))
  }

  private def programCard(fullInfo: FullInfo, element: TurtleStitchRecreateShapeInteractionLegacy, answer: Var[ProgrammingState],
      uploaded: Signal[Option[ProgrammingState]]): ElementCard = {
    val title = WorkbookContent(InteractionEditorLabel.ProgrammingEditor("Canvas"))
    // Workbooks without programming languages keep their Snap! projects as blocks.
    val offered = fullInfo.signals.availableProgrammingLanguages.map(languages => if languages.isEmpty then Seq(SnapLanguage) else languages)
    ElementCard(fullInfo, title, div(cls := "program-card",
      div(cls := "program-card__preview program-card__preview--static",
        child <-- uploaded.map(_.isDefined).distinct.map {
          case false => p(cls := "program-card__empty",
            child.text <-- fullInfo.signals.textSignal(InteractionEditorLabel.TurtleStitch("NothingUploaded")))
          case true => WorkbookContentPreview.program(fullInfo, fullInfo.signals.textSignal(title), () =>
            CodeView.selectedProgram(answer.signal.map(ProgrammingState.readable), fullInfo.homepage.programmingLanguage.signal,
              offered, fullInfo.signals.currentLanguage, fullInfo.signals.flowchartShown, SnapCodeEditorConfig.Testing,
              fullProject = true))
        }),
      div(cls := "program-card__bar",
        EvaProjectControls.lineTransfers(answer, config.enabledLanguages, WorkbookEvaEditor.environment(fullInfo, element), Val(config),
          fullInfo.signals.textSignal(InteractionEditorLabel.ProgramExecution("DownloadAs"))),
        ExerciseLinkButton(fullInfo, element))))
  }

  /** The uploaded project's drawing; nothing before an upload. */
  private def drawingCard(fullInfo: FullInfo, element: TurtleStitchRecreateShapeInteractionLegacy,
      uploaded: Signal[Option[ProgrammingState]]): ElementCard =
    ElementCard.preview(fullInfo, WorkbookContent(InteractionEditorLabel.ProgrammingEditor("TurtleOutput")), div(
      child.maybe <-- uploaded.map(_.isDefined).distinct.map(Option.when(_)(
        StaticTurtleDrawing(uploaded.map(_.getOrElse(element.defaultValue)), fullInfo.signals.messages).getDomElement()))))
}
