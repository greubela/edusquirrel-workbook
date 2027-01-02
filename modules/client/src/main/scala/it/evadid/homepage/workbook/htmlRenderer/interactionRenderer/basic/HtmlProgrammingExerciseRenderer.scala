package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.state.{Loadable, LoadableSignals}
import it.evadid.core.datastructures.language.AppLanguage.SnapLanguage
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.elements.WorkbookContent.DerivedContent
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.code.eva.{CodeView, EvaEditorConfig}
import it.evadid.homepage.webElements.editor.code.snap.SnapCodeEditorConfig
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.{DerivedContentView, WorkbookContentView}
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
import it.evadid.workbook.reports.GradedPart
import it.evadid.workbook.abstractions.InteractionFormat.ProgrammingExerciseFormat
import it.evadid.core.datastructures.language.LanguageMapContentId

/** All programming exercises share the same answer-bound editor and feedback; their previews are derived content
  * ([[ProgrammingExercise.overviewPreviews]], [[ProgrammingExercise.sidePreviews]]) of the answer.
  */
case object HtmlProgrammingExerciseRenderer extends LineBasedRenderingFactory[ProgrammingExercise] {
  /** Eva's configuration for `element` ([[EvaEditorConfig.forExercise]]). */
  private[homepage] def config(element: ProgrammingExercise): EvaEditorConfig = EvaEditorConfig.forExercise(element.editorConfig)

  /** The cards of `contents`, previews of `answer` to `element`. */
  private def previewCards(fullInfo: FullInfo, element: ProgrammingExercise, answer: Signal[ProgrammingState],
      contents: Seq[DerivedContent]): Seq[ElementCard] =
    contents.map(ElementCard.derived(DerivedContentView.Sources(fullInfo, Some(element -> answer)), _))

  private def task(element: ProgrammingExercise) = element.instructionText.orElse(
    Option.when(element.shapeGraders.nonEmpty)(
      InteractionEditorLabel.TurtleStitch("RecreateShapeInstruction")))

  /** What the overview line shows of `answer`, as cards ([[AtomarLineRendering.cardLineContent]]): the program card,
    * opening `editor` where given, and the previews. The grading page and the class overview show answers with it.
    */
  private[homepage] def answerPreview(fullInfo: FullInfo, element: ProgrammingExercise, answer: Signal[ProgrammingState],
      editor: Option[() => HtmlAppElement]): Element =
    AtomarLineRendering.cardLineContent(element, ProgrammingExerciseLine.programCard(fullInfo, answer, config(element), editor) +:
      previewCards(fullInfo, element, answer, element.overviewPreviews))

  private[homepage] def editor(fullInfo: FullInfo, element: ProgrammingExercise, answer: Var[ProgrammingState]): EditorShell =
    ProgrammingExerciseLine.editor(fullInfo, GradedPart.whole(element), answer, config(element), task(element),
      previewCards(fullInfo, element, answer.signal, element.sidePreviews), DerivedContentView.Sources(fullInfo, Some(element -> answer.signal)))

  /** Resource loading and parsing run asynchronously. Read-only projects never write into the answer history. */
  private def readOnlyRendering(fullInfo: FullInfo, element: ProgrammingExercise): AtomarLineRendering = {
    val loading: Future[ProgrammingState] = element.providedProject match {
      case Some(path) =>
        fullInfo.contentControl.fileFactory.relativeToTechnicalResources(path).loadData().map(file =>
          ProgrammingStateConverter.readState(file.fileDataAsUtf8String, SnapLanguage,
            element.editorConfig.allowedDependencies.toSet).orThrow)
      case None => Future.successful(element.initProgram)
    }
    val loaded = LoadableSignals.fromFuture(loading)

    def program(fullProject: Boolean): Element = div(
      child <-- loaded.map {
        case Loadable.Pending => p(child.text <-- fullInfo.signals.textSignal(InteractionEditorLabel.ProgrammingEditor("ProjectLoading")))
        case failed: Loadable.Failed => p(role := "alert", title := failed.message,
          child.text <-- fullInfo.signals.textSignal(InteractionEditorLabel.ProgrammingEditor("ProjectLoadError")))
        case Loadable.Ready(state) => CodeView.selectedProgram(Val(state), fullInfo.homepage.programmingLanguage.signal,
          Val(element.editorConfig.allowedLanguages), fullInfo.signals.currentLanguage, fullInfo.signals.flowchartShown,
          config(element).snapConfig,
          fullProject = fullProject)
      })

    def viewer: HtmlAppElement = new HtmlAppElement {
      override def getDomElement(): Element = div(cls := "editor-with-side-panel", dataAttr("read-only") := "true",
        div(cls := "fullscreen-editor", program(fullProject = true)),
        div(cls := "editor-side-panel editor-appearance", dataAttr("editor-theme") := "light",
          h3(child.text <-- fullInfo.signals.textSignal(InteractionEditorLabel.ProgrammingEditor("TurtleOutput"))),
          child.maybe <-- loaded.map(_.toOption.map(state => StaticTurtleDrawing(Val(state), fullInfo.signals.messages).getDomElement()))))
    }

    val projectCard = AtomarLineRendering.editorCard(fullInfo, element, InteractionEditorLabel.TurtleStitch("ProvidedProject"),
      program(fullProject = false), () => viewer, clickToEdit = false)
    val download = element.providedProject.toSeq.map(path => ElementCard(fullInfo,
      WorkbookContent(InteractionEditorLabel.TurtleStitch("DownloadButton")),
      HtmlTurtleStitchRendererHelper.renderDownloadButton(fullInfo, InteractionEditorLabel.TurtleStitch("DownloadButton"), path)))
    AtomarLineRendering.cardLine(fullInfo, element, projectCard +: download)
  }

  override protected def createRendering(fullInfo: FullInfo, element: ProgrammingExercise): AtomarLineRendering =
    if element.editorConfig.readOnly then readOnlyRendering(fullInfo, element)
    else line(fullInfo, element, GradedPart.whole(element), task(element))

  /** The line of the editable `element` reporting on `part` (the whole exercise, or a stage of it), with `task` as its text
    * and `details` as the cards below it in the editor.
    */
  private def line(fullInfo: FullInfo, element: ProgrammingExercise, part: GradedPart[ProgrammingExerciseFormat.type],
      task: Option[LanguageMapContentId], details: () => Seq[ElementCard] = () => Nil): AtomarLineRendering = {
    val answer = fullInfo.interactions.boundVar(element, UpdateImportance.MAJOR)
    ProgrammingExerciseLine(fullInfo, part, answer, config(element), task,
      overviewCards = previewCards(fullInfo, element, answer.signal, element.overviewPreviews),
      offersDrawing = element.lineShowsDrawing,
      modules = () => details() ++ previewCards(fullInfo, element, answer.signal, element.sidePreviews),
      sources = DerivedContentView.Sources(fullInfo, Some(element -> answer.signal)))
  }

  /** A stage of a shared exercise (docs/architecture/programming-exercise-stages.md): the exercise's line with the stage's texts,
    * checking the stage's tests; every stage edits the one shared answer.
    */
  object Stage extends LineBasedRenderingFactory[ProgrammingExerciseStage] {
    override protected def createRendering(fullInfo: FullInfo, stage: ProgrammingExerciseStage): AtomarLineRendering =
      line(fullInfo, stage.exercise, stage.part, Some(stage.instructionText), () => stage.details.map(detail =>
        ElementCard(fullInfo, WorkbookContent(detail.title), WorkbookContentView(fullInfo, detail.text))))
  }
}
