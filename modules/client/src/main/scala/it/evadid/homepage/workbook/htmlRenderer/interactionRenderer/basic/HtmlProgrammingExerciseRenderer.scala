package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.SnapLanguage
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.elements.WorkbookContent.DerivedContent
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.code.eva.{CodeView, EvaEditorConfig}
import it.evadid.homepage.webElements.editor.code.snap.SnapCodeEditorConfig
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.DerivedContentView
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch.{HtmlTurtleStitchRendererHelper, StaticTurtleDrawing}
import it.evadid.homepage.webElements.editor.EditorShell
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.ProgrammingExerciseLine
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.programming.{ProgrammingExercise, ProgrammingExerciseStage}
import it.evadid.workbook.sync.UpdateImportance

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.control.NonFatal
import it.evadid.workbook.reports.GradedPart
import it.evadid.workbook.abstractions.InteractionFormat.TurtleRecreateShapeInteractionFormat
import it.evadid.core.datastructures.language.LanguageMapContentId

/** All programming exercises share the same answer-bound editor and feedback; their previews are derived content
  * ([[ProgrammingExercise.overviewPreviews]], [[ProgrammingExercise.sidePreviews]]) of the answer.
  */
case object HtmlProgrammingExerciseRenderer extends LineBasedRenderingFactory[ProgrammingExercise] {
  /** Eva's configuration for `element`: its languages, Snap palette and project transfers. */
  private[homepage] def config(element: ProgrammingExercise): EvaEditorConfig =
    EvaEditorConfig(enabledLanguages = element.editorConfig.allowedLanguages,
      snapConfig = SnapCodeEditorConfig.forProgramming(element.editorConfig), projectUpload = element.editorConfig.projectUpload,
      projectDownload = element.editorConfig.projectDownload)

  /** The cards of `contents`, previews of `answer` to `element`. */
  private def previewCards(fullInfo: FullInfo, element: ProgrammingExercise, answer: Signal[ProgrammingState],
      contents: Seq[DerivedContent]): Seq[ElementCard] =
    contents.map(ElementCard.derived(DerivedContentView.Sources(fullInfo, Some(element -> answer)), _))

  private def task(element: ProgrammingExercise) = element.instructionText.orElse(
    Option.when(element.shapeGrader.nonEmpty)(
      InteractionEditorLabel.TurtleStitch("RecreateShapeInstruction")))

  /** What the overview line shows of `answer`, without the button opening the editor: the program in the exercise's
    * languages and its previews; the grading page shows submitted answers with it.
    */
  private[homepage] def answerPreview(fullInfo: FullInfo, element: ProgrammingExercise, answer: Signal[ProgrammingState]): Seq[Element] =
    ProgrammingExerciseLine.programView(fullInfo, answer, config(element)) +:
      previewCards(fullInfo, element, answer, element.overviewPreviews).map(_.getDomElement())

  private[homepage] def editor(fullInfo: FullInfo, element: ProgrammingExercise, answer: Var[ProgrammingState]): EditorShell =
    ProgrammingExerciseLine.editor(fullInfo, GradedPart.whole(element), answer, config(element), task(element),
      previewCards(fullInfo, element, answer.signal, element.sidePreviews))

  /** Resource loading and parsing run asynchronously. Read-only projects never write into the answer history. */
  private def readOnlyRendering(fullInfo: FullInfo, element: ProgrammingExercise): AtomarLineRendering = {
    val loading: Future[ProgrammingState] = element.providedProject match {
      case Some(path) =>
        fullInfo.contentControl.fileFactory.relativeToTechnicalResources(path).loadData().map(file =>
          ProgrammingStateConverter.readState(file.fileDataAsUtf8String, SnapLanguage,
            element.editorConfig.allowedDependencies.toSet).orThrow)
      case None => Future.successful(element.initProgram)
    }
    val loaded = EventStream.fromFuture(loading.map(value => Right(value): Either[Throwable, ProgrammingState])
      .recover { case NonFatal(error) => Left(error) }).map(value => Option(value)).toSignal(None)

    def program(fullProject: Boolean): Element = div(
      child <-- loaded.map {
        case None => p(child.text <-- fullInfo.signals.textSignal(InteractionEditorLabel.ProgrammingEditor("ProjectLoading")))
        case Some(Left(error)) => p(role := "alert", title := Option(error.getMessage).getOrElse(""),
          child.text <-- fullInfo.signals.textSignal(InteractionEditorLabel.ProgrammingEditor("ProjectLoadError")))
        case Some(Right(state)) => CodeView.selectedProgram(Val(state), fullInfo.homepage.programmingLanguage.signal,
          Val(element.editorConfig.allowedLanguages), fullInfo.signals.currentLanguage, fullInfo.signals.flowchartShown,
          config(element).snapConfig,
          fullProject = fullProject)
      })

    def viewer: HtmlAppElement = new HtmlAppElement {
      override def getDomElement(): Element = div(cls := "editor-with-side-panel", dataAttr("read-only") := "true",
        div(cls := "fullscreen-editor", program(fullProject = true)),
        div(cls := "editor-side-panel editor-appearance", dataAttr("editor-theme") := "light",
          h3(child.text <-- fullInfo.signals.textSignal(InteractionEditorLabel.ProgrammingEditor("TurtleOutput"))),
          child.maybe <-- loaded.map(_.flatMap(_.toOption).map(state => StaticTurtleDrawing(Val(state), fullInfo.signals.messages).getDomElement()))))
    }

    val projectCard = AtomarLineRendering.editorCard(fullInfo, element, InteractionEditorLabel.TurtleStitch("ProvidedProject"),
      program(fullProject = false), () => viewer)
    val download = element.providedProject.toSeq.map(path => ElementCard(fullInfo,
      WorkbookContent(InteractionEditorLabel.TurtleStitch("DownloadButton")),
      HtmlTurtleStitchRendererHelper.renderDownloadButton(fullInfo, InteractionEditorLabel.TurtleStitch("DownloadButton"), path)))
    AtomarLineRendering.cardLine(fullInfo, element, projectCard +: download)
  }

  override protected def createRendering(fullInfo: FullInfo, element: ProgrammingExercise): AtomarLineRendering =
    if element.editorConfig.readOnly then readOnlyRendering(fullInfo, element)
    else line(fullInfo, element, GradedPart.whole(element), task(element))

  /** The line of the editable `element` reporting on `part` (the whole exercise, or a stage of it), with `task` as its text. */
  private def line(fullInfo: FullInfo, element: ProgrammingExercise, part: GradedPart[TurtleRecreateShapeInteractionFormat.type],
      task: Option[LanguageMapContentId]): AtomarLineRendering = {
    val answer = fullInfo.interactions.boundVar(element, UpdateImportance.MAJOR)
    ProgrammingExerciseLine(fullInfo, part, answer, config(element), task,
      overviewCards = previewCards(fullInfo, element, answer.signal, element.overviewPreviews),
      sideCards = () => previewCards(fullInfo, element, answer.signal, element.sidePreviews))
  }

  /** A stage of a shared exercise (docs/architecture/programming-exercise-stages.md): the exercise's line with the stage's text,
    * checking the stage's tests; every stage edits the one shared answer.
    */
  object Stage extends LineBasedRenderingFactory[ProgrammingExerciseStage] {
    override protected def createRendering(fullInfo: FullInfo, stage: ProgrammingExerciseStage): AtomarLineRendering =
      line(fullInfo, stage.exercise, stage.part, Some(stage.instructionText))
  }
}
