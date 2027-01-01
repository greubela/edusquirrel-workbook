package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent
import it.evadid.workbook.elements.{ContentView, DrawingSource, ProgramSource, WorldSource}
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.robot.{LeftRobotWorld, RobotWorldPicture}
import it.evadid.workbook.interactions.programming.programmingExerciseRobot.RecreateWorldGrader
import it.evadid.vm.execution.robot.RobotWorld
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.LatestResultStatus
import it.evadid.homepage.webElements.editor.code.eva.CodeView
import it.evadid.homepage.webElements.editor.code.eva.EvaEditorLabels
import it.evadid.vm.conversion.Consequence
import it.evadid.homepage.webElements.editor.code.eva.program.{PreviewRuns, ProgramRunState, ProgramTraceSource, ProgrammingExecutionPanel}
import it.evadid.homepage.control.analysis.ProgramAnalyzer
import it.evadid.homepage.webElements.editor.config.FractionalCodeEditorConfigVars.runnerVar
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic.ProgramDataPreview
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.clustering.NeighbourFigure
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps.{RobotStepPanel, SortStepPanel, TurtleStepPanel}
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch.{CompareShapePreview, StaticTurtleDrawing, TurtleDrawingScenes, TurtleJsxGraphRenderer}
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateSnapStructured}
import it.evadid.workbook.abstractions.{ElementId, InteractionEditorLabel}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeComparison
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.execution.{ModuleInputs, ProgramEntry, ProgramRunRequest}

import scala.concurrent.Future
import scala.util.Success
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** The one rendering of a [[ContentView]], wherever derived content stands: in a content display, an item or an option
  * ([[WorkbookContentView]], [[WorkbookContentPreview]]), in a programming exercise's line or in Eva's side panel. Only
  * [[Sources]] turns sources into signals; the views see signals only. Framing is the caller's: the view is the content.
  */
object DerivedContentView {
  /** A program source as signals: the program and, for an exercise's answer, the exercise (whose runs a console shows). */
  final case class ResolvedProgram(state: Signal[ProgrammingState], exercise: Option[ProgrammingExercise]) {
    /** The program's own run, as the learner's Run reads its exercise's inputs ([[ProgrammingExercise.inputs]]). */
    def run: ProgramRunRequest = ProgramRunRequest(inputs = exercise.fold(ModuleInputs.none)(_.inputs))
  }

  /** A drawing source: a turtle graphic (compared as `comparison` says, with what a program draws from `entry`), known once
    * a sample solution ran where it is a recreate-shape target
    * ([[it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeTarget]]), an image, or what a program draws.
    */
  enum ResolvedDrawing {
    case Graphic(graphic: Future[TurtleGraphic], comparison: ShapeComparison, entry: ProgramEntry = ProgramEntry.start)
    case Image(image: Signal[LanguageMapContent.Image])
    case Drawn(program: ResolvedProgram)
  }

  /** A world source: a grader's start at once, its target once its sample solution ran where it has one, or what a
    * program leaves of `start`, run as `run` asks.
    */
  enum ResolvedWorld {
    case Known(world: Future[RobotWorld])
    case LeftBy(program: Signal[ProgrammingState], start: RobotWorld, run: ProgramRunRequest, runs: PreviewRuns)
  }

  /** Resolves sources for content shown in the line or editor of `own`, a programming exercise showing `ownAnswer`
    * (the bound answer, or a submitted one on the grading page), or outside any exercise. References name exercises of
    * the open workbook ([[it.evadid.workbook.elements.structure.ContentReferences]]), which checked them on loading; a
    * source that cannot be resolved (no workbook open) shows nothing. Programs are analysed by `analyzer`.
    */
  final case class Sources(fullInfo: FullInfo, own: Option[(ProgrammingExercise, Signal[ProgrammingState])] = None,
      analyzer: ProgramAnalyzer = ProgramAnalyzer.shared) {
    private def exercise(elementId: ElementId): Option[ProgrammingExercise] =
      fullInfo.current.workbookInfo.flatMap(_.loadedWorkbook.contentReferences.exercise(elementId))

    def program(source: ProgramSource): Option[ResolvedProgram] = source match {
      case ProgramSource.Fixed(state) => Some(ResolvedProgram(Val(state), None))
      case ProgramSource.Localized(id) => Some(ResolvedProgram(fullInfo.signals.contentSignal(id).map {
        case LanguageMapContent.Code(language, code) => ProgrammingState.fromRaw(code, language, KnownDependencies.libraries)
        // Only code is a program; other content shows an empty one.
        case _ => ProgrammingStateSnapStructured.empty
      }, None))
      case ProgramSource.OwnAnswer => own.map((exercise, answer) => ResolvedProgram(answer, Some(exercise)))
      case ProgramSource.AnswerOf(elementId) =>
        exercise(elementId).map(exercise => ResolvedProgram(fullInfo.interactions.answerSignal(exercise), Some(exercise)))
    }

    /** How previews run `resolved`: as runs of its exercise's answers, else unrecorded. */
    def runs(resolved: ResolvedProgram): PreviewRuns = resolved.exercise
      .fold(PreviewRuns.unrecorded(fullInfo.workbookContextInformation))(PreviewRuns.of(fullInfo.interactions, _))

    def drawing(source: DrawingSource): Option[ResolvedDrawing] = source match {
      case DrawingSource.Fixed(graphic) => Some(ResolvedDrawing.Graphic(Future.successful(graphic), ShapeComparison()))
      case DrawingSource.Localized(id) => Some(ResolvedDrawing.Image(fullInfo.signals.contentSignal(id).map(LanguageMapContent.Image.of)))
      case DrawingSource.TargetOf(elementId, testId) => exercise(elementId).flatMap(_.shapeGrader(testId))
        .flatMap(grader => grader.targetDrawing(fullInfo.workbookContextInformation)
          .map(ResolvedDrawing.Graphic(_, grader.comparison, grader.entry)))
      case DrawingSource.DrawnBy(program) => this.program(program).map(ResolvedDrawing.Drawn(_))
    }

    /** The recreate-world grader `testId` of the exercise `elementId`. */
    def worldGrader(elementId: ElementId, testId: String): Option[RecreateWorldGrader] = exercise(elementId).flatMap(_.worldGrader(testId))

    def world(source: WorldSource): Option[ResolvedWorld] = source match {
      case WorldSource.StartOf(elementId, testId) => worldGrader(elementId, testId).map(grader => ResolvedWorld.Known(Future.successful(grader.start)))
      case WorldSource.TargetOf(elementId, testId) =>
        worldGrader(elementId, testId).map(grader => ResolvedWorld.Known(grader.targetWorld(fullInfo.workbookContextInformation)))
      case WorldSource.LeftBy(program, elementId) => for {
        resolved <- this.program(program)
        exercise <- this.exercise(elementId)
        start <- exercise.startWorld
      } yield ResolvedWorld.LeftBy(resolved.state, start, ProgramRunRequest(inputs = exercise.inputs), runs(resolved))
    }

    private[DerivedContentView] def graphic(source: DrawingSource): Option[ResolvedDrawing.Graphic] = drawing(source).collect {
      case graphic: ResolvedDrawing.Graphic => graphic
    }
  }

  /** `view` named `name`, from `sources`; nothing where a source cannot be resolved. */
  def apply(sources: Sources, view: ContentView, name: Signal[String]): Element = {
    val fullInfo = sources.fullInfo
    lazy val status = LatestResultStatus.Labels.fromContent(id => fullInfo.signals.textSignal(id), fullInfo.signals.messages)
    val shown: Option[Element] = view match {
      case ContentView.Program(source) => sources.program(source).map(resolved => program(fullInfo, resolved.state))
      case ContentView.Drawing(source, markedLine) => sources.drawing(source).map {
        case ResolvedDrawing.Graphic(graphic, _, _) => known(graphic)(board(_, markedLine, name, fullInfo.signals.textSignal(TurtleJsxGraphRenderer.ResetViewLabel)))
        case ResolvedDrawing.Image(image) => HtmlImageElement(fullInfo, image).getDomElement()
        case ResolvedDrawing.Drawn(program) => StaticTurtleDrawing(program.state, fullInfo.signals.messages, sources.analyzer, program.run).getDomElement()
      }
      case ContentView.Comparison(actual, target) => for {
        program <- sources.program(actual)
        target <- sources.graphic(target)
      } yield known(target.graphic)(CompareShapePreview(fullInfo, program.state, _, target.comparison, analyzer = sources.analyzer,
        entry = target.entry).getDomElement())
      case ContentView.Steps(program, frame) => sources.program(program).map { resolved =>
        def panel(target: Option[TurtleGraphic], run: ProgramRunRequest) = new TurtleStepPanel(resolved.state, id => fullInfo.signals.textSignal(id), status,
          analyzer = sources.analyzer, target = target, run = run).getDomElement()
        frame.flatMap(sources.graphic).fold(panel(None, resolved.run))(target => known(target.graphic)(graphic => panel(Some(graphic), ProgramRunRequest(target.entry))))
      }
      case ContentView.Console(program) => sources.program(program).flatMap(resolved =>
        resolved.exercise.map(exercise => console(fullInfo, exercise, resolved.state, sources.analyzer)))
      case ContentView.Data(program, dataView) => sources.program(program).map(resolved =>
        new ProgramDataPreview(resolved.state, dataView, sources.runs(resolved), id => fullInfo.signals.textSignal(id), status).getDomElement())
      case ContentView.DataSteps(program, dataView) => for {
        resolved <- sources.program(program)
        list <- dataView.startingList
      } yield new SortStepPanel(resolved.state, dataView.run, list, sources.runs(resolved), id => fullInfo.signals.textSignal(id), status).getDomElement()
      case ContentView.World(source) => sources.world(source).map {
        case ResolvedWorld.Known(world) => known(world)(RobotWorldPicture(_, name))
        case ResolvedWorld.LeftBy(program, start, run, runs) =>
          new LeftRobotWorld(program, start, run, runs, name, id => fullInfo.signals.textSignal(id), status).getDomElement()
      }
      case ContentView.WorldSteps(program, WorldSource.StartOf(elementId, testId)) => for {
        resolved <- sources.program(program)
        grader <- sources.worldGrader(elementId, testId)
      } yield known(grader.targetWorld(fullInfo.workbookContextInformation))(target =>
        new RobotStepPanel(resolved.state, grader, target, sources.runs(resolved), id => fullInfo.signals.textSignal(id), status).getDomElement())
      // Steps start from a start world ([[ContentView.problems]]).
      case ContentView.WorldSteps(_, _) => None
      case ContentView.Neighbours(example, k) => Some(NeighbourFigure(example, k, name, id => fullInfo.signals.textSignal(id)))
    }
    shown.getOrElse(div(cls := "derived-content--unresolved"))
  }

  /** `view` of `value` once it is known: at once when it is, else after it arrives (a target its sample solution leaves). */
  private def known[T](value: Future[T])(view: T => Element): Element = value.value match {
    case Some(Success(known)) => view(known)
    case _ => div(child.maybe <-- EventStream.fromFuture(value).map(known => Some(view(known))).toSignal(None))
  }

  /** A read-only program in the selected programming language. */
  def program(fullInfo: FullInfo, state: Signal[ProgrammingState]): Element =
    CodeView.selectedProgram(state, fullInfo.homepage.programmingLanguage.signal,
      fullInfo.homepage.programmingLanguage.signal.map(language => Seq(language)), fullInfo.signals.currentLanguage,
      fullInfo.signals.flowchartShown)

  /** A turtle graphic's board; one with `markedLine` highlights that line. A graphic that cannot be drawn leaves it empty. */
  private def board(graphic: TurtleGraphic, markedLine: Option[Int], name: Signal[String], resetText: Signal[String]): Element =
    div(cls := "derived-content__board", markedLine.fold(TurtleDrawingScenes.targetScene(graphic))(
      TurtleDrawingScenes.highlightedLineScene(graphic, _)).toOption.map(TurtleJsxGraphRenderer.render(_, name, resetText)))

  /** The console of `exercise`'s run, which Eva's program output tab shares: what Run executes is `answer` itself. */
  private def console(fullInfo: FullInfo, exercise: ProgrammingExercise, answer: Signal[ProgrammingState], analyzer: ProgramAnalyzer): Element = {
    val labels = EvaEditorLabels.fromContent(fullInfo.signals.textSignal, fullInfo.signals.messages)
    val run = ProgramRunState.shown(ProgramRunState.of(answer, Val(Some(Seq.empty[StructurePath])), Val(Consequence.Unchanged), analyzer), labels)
    // Eva's colours, without its shell.
    div(cls := "editor-appearance", ProgramTraceSource.of(fullInfo.interactions, exercise, fullInfo.loggerSystemInfo.uiAndDomLogger,
      fullInfo.homepage.structureEditorConfig.runnerVar).map(ProgrammingExecutionPanel(run, labels.execution, _).getDomElement()))
  }
}
