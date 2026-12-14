package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic

import it.evadid.workbook.interactions.programming.{ExercisePreview, ProgrammingExercise}

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.geometry.Point
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.code.EvaEditor.CodeView
import it.evadid.core.datastructures.language.AppLanguage.SnapLanguage
import it.evadid.vm.conversion.ProgrammingStateConverter
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EvaEditorConfig, EvaEditorLabels}
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.{ProgramAnalyzer, ProgramRunState, ProgramTraceSource, ProgrammingExecutionPanel}
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.homepage.webElements.editor.code.SnapEditor.SnapCodeEditorConfig
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory.LineBasedRenderingFactory
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps.TurtleStepPanel
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch.{CompareShapePreview, StaticTurtleDrawing, HtmlTurtleStitchRendererHelper}
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.{EditorWithSidePanel, ProgrammingExerciseLine}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{RecreateShapeGrader, TurtleGraphic}
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.workbook.sync.UpdateImportance

/** All programming exercises share the same answer-bound editor, feedback and preview cards. */
case object HtmlProgrammingExerciseRenderer extends LineBasedRenderingFactory[ProgrammingExercise] {
  /** Editor side module replaying the drawing of the bound answer step by step. */
  private[homepage] def turtleStepsCard(fullInfo: FullInfo, source: Signal[ProgrammingState],
      analyzer: ProgramAnalyzer = ProgramAnalyzer.shared, frame: Seq[Point[Double]] = Nil): ElementCard =
    ElementCard(fullInfo, InteractionEditorLabel.TurtleSteps("Title"),
      new TurtleStepPanel(source, id => fullInfo.signals.textSignal(id), analyzer = analyzer, frame = frame).getDomElement(),
      icon = Some(UiIcon.Steps))

  private def framePoints(target: TurtleGraphic) =
    scala.util.Try(target.renderMovements.flatMap(movement => Seq(movement.start, movement.end)).distinct).getOrElse(Nil)

  private def config(element: ProgrammingExercise): EvaEditorConfig =
    EvaEditorConfig(enabledLanguages = element.editorConfig.allowedLanguages,
      snapConfig = SnapCodeEditorConfig.forProgramming(element.editorConfig), projectUpload = element.editorConfig.projectUpload,
      projectDownload = element.editorConfig.projectDownload)

  private def shapeCards(fullInfo: FullInfo, element: ProgrammingExercise, answer: Var[ProgrammingState]): Seq[ElementCard] =
    element.gradingElements.collect { case grader: RecreateShapeGrader =>
      ElementCard(fullInfo, InteractionEditorLabel.ProgrammingEditor("GradingPanel"),
        CompareShapePreview(fullInfo, answer.signal, grader.desiredResult, grader.comparisonPolicy).getDomElement(),
        icon = Some(UiIcon.Compare))
    }

  /** The console of the exercise's run, which Eva's program output tab shares: the line holds no drafts, so what Run
    * executes is the answer itself.
    */
  private def consoleCard(fullInfo: FullInfo, element: ProgrammingExercise, answer: Var[ProgrammingState]): ElementCard = {
    val labels = EvaEditorLabels.fromContent(fullInfo.signals.textSignal)
    val run = ProgramRunState.of(answer.signal, Val(Some(Seq.empty[StructurePath])), Val(None), ProgramAnalyzer.shared, labels)
    ElementCard(fullInfo, InteractionEditorLabel.ProgramExecution("Console"),
      // Eva's colours, without its shell.
      div(cls := "editor-appearance", ProgrammingExecutionPanel(run, labels.execution,
        ProgramTraceSource.of(fullInfo.interactions, element, fullInfo.loggerSystemInfo.uiAndDomLogger)).getDomElement()),
      icon = Some(UiIcon.Console))
  }

  /** The cards of the line's [[ProgrammingExercise.previews]], in their order. */
  private def previewCards(fullInfo: FullInfo, element: ProgrammingExercise, answer: Var[ProgrammingState]): Seq[ElementCard] =
    element.previews.flatMap {
      case ExercisePreview.Turtle => Some(shapeCards(fullInfo, element, answer)).filter(_.nonEmpty).getOrElse(Seq(
        ElementCard(fullInfo, InteractionEditorLabel.ProgrammingEditor("TurtleOutput"), StaticTurtleDrawing(answer.signal).getDomElement())))
      case ExercisePreview.Console => Seq(consoleCard(fullInfo, element, answer))
    }

  /** The parts of the starting program the exercise locks, as a hint: Snap does not block their editing, and in the text
    * editors it explains the greyed definitions. The grader checks them.
    */
  private[basic] def lockedCard(fullInfo: FullInfo, element: ProgrammingExercise): Option[ElementCard] = {
    val allowed = element.editorConfig.allowedChanges
    val functions = allowed.lockedFunctions(element.initProgram).map(_.label)
    val texts = Option.when(functions.nonEmpty)(fullInfo.signals.textSignal(InteractionEditorLabel.ProgrammingEditor("LockedFunctions"))
      .map(_.replace("{functions}", functions.mkString(", ")))).toSeq ++
      Option.when(allowed.locksDependencies)(fullInfo.signals.textSignal(InteractionEditorLabel.ProgrammingEditor("LockedDependencies")))
    Option.when(texts.nonEmpty)(ElementCard(fullInfo, InteractionEditorLabel.ProgrammingEditor("LockedTitle"),
      div(cls := "locked-functions-hint", texts.map(text => p(child.text <-- text))), icon = Some(UiIcon.Info)))
  }

  private def sideCards(fullInfo: FullInfo, element: ProgrammingExercise, answer: Var[ProgrammingState]): Seq[ElementCard] =
    lockedCard(fullInfo, element).toSeq ++ element.dataView.toSeq.map(view => ElementCard(fullInfo, InteractionEditorLabel.ProgramData("Title"),
      new ProgramDataPreview(answer, view, id => fullInfo.signals.textSignal(id)).getDomElement(), icon = Some(UiIcon.Data))) ++
      shapeCards(fullInfo, element, answer) ++ element.gradingElements.collect { case grader: RecreateShapeGrader =>
        turtleStepsCard(fullInfo, answer.signal, frame = framePoints(grader.desiredResult))
      }

  private def task(element: ProgrammingExercise) = element.instructionText.orElse(
    Option.when(element.gradingElements.exists(_.isInstanceOf[RecreateShapeGrader]))(
      InteractionEditorLabel.TurtleStitch("RecreateShapeInstruction")))

  private[homepage] def editor(fullInfo: FullInfo, element: ProgrammingExercise, answer: Var[ProgrammingState]): EditorWithSidePanel =
    ProgrammingExerciseLine.editor(fullInfo, element, answer, config(element), task(element), sideCards(fullInfo, element, answer))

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
      .recover { case scala.util.control.NonFatal(error) => Left(error) }).map(value => Option(value)).toSignal(None)

    def program(fullProject: Boolean): Element = div(
      child <-- loaded.map {
        case None => p(child.text <-- fullInfo.signals.textSignal(InteractionEditorLabel.ProgrammingEditor("ProjectLoading")))
        case Some(Left(error)) => p(role := "alert", title := Option(error.getMessage).getOrElse(""),
          child.text <-- fullInfo.signals.textSignal(InteractionEditorLabel.ProgrammingEditor("ProjectLoadError")))
        case Some(Right(state)) => CodeView.selectedProgram(Val(state), fullInfo.homepage.programmingLanguage,
          Val(element.editorConfig.allowedLanguages), fullInfo.signals.textSignal(CodeView.tabsLabel),
          fullInfo.signals.currentLanguage, config(element).snapConfig, fullProject = fullProject)
      })

    def viewer: HtmlAppElement = new HtmlAppElement {
      override def getDomElement(): Element = div(cls := "editor-with-side-panel", dataAttr("read-only") := "true",
        div(cls := "fullscreen-editor", program(fullProject = true)),
        div(cls := "editor-side-panel editor-appearance", dataAttr("editor-theme") := "light",
          h3(child.text <-- fullInfo.signals.textSignal(InteractionEditorLabel.ProgrammingEditor("TurtleOutput"))),
          child.maybe <-- loaded.map(_.flatMap(_.toOption).map(state => StaticTurtleDrawing(Val(state)).getDomElement()))))
    }
    val projectCard = AtomarLineRendering.editorCard(fullInfo, InteractionEditorLabel.TurtleStitch("ProvidedProject"),
      program(fullProject = false), () => viewer)
    val download = element.providedProject.toSeq.map(path => ElementCard(fullInfo,
      InteractionEditorLabel.TurtleStitch("DownloadButton"),
      HtmlTurtleStitchRendererHelper.renderDownloadButton(fullInfo, InteractionEditorLabel.TurtleStitch("DownloadButton"), path)))
    AtomarLineRendering.cardLine(fullInfo, element, projectCard +: download)
  }

  override protected def createRendering(fullInfo: FullInfo, element: ProgrammingExercise): AtomarLineRendering =
    if element.editorConfig.readOnly then readOnlyRendering(fullInfo, element)
    else {
      val answer = fullInfo.interactions.boundVar(element, UpdateImportance.MAJOR)
      ProgrammingExerciseLine(fullInfo, element, answer, config(element), task(element),
        overviewCards = previewCards(fullInfo, element, answer), sideCards = () => sideCards(fullInfo, element, answer))
    }
}
