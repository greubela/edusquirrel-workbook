package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import it.evadid.homepage.control.singletons.PageWorkers
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.state.LoadableSignals
import it.evadid.core.datastructures.language.LanguageMapContent
import it.evadid.workbook.elements.{ContentView, DrawingMark, DrawingSource, ProgramSource, StepSequence, StepSource, WorldSource}
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.robot.{CompareWorldPreview, RobotWorldPicture}
import it.evadid.workbook.interactions.programming.programmingExerciseRobot.RecreateWorldGrader
import it.evadid.vm.execution.robot.RobotWorld
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.LatestResultStatus
import it.evadid.homepage.webElements.editor.code.eva.CodeView
import it.evadid.homepage.webElements.editor.code.eva.EvaEditorLabels
import it.evadid.vm.conversion.Consequence
import it.evadid.homepage.webElements.editor.code.eva.program.{PreviewRuns, ProgramRunState, ProgramTraceSource, ProgrammingExecutionPanel}
import it.evadid.workbook.interactions.programming.forms.ProgramForms
import it.evadid.homepage.webElements.editor.config.FractionalCodeEditorConfigVars.runnerVar
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic.ProgramDataPreview
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.clustering.NeighbourFigure
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps.{NumberBars, StepsView}
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch.{CompareShapePreview, StaticTurtleDrawing, TurtleJsxGraphRenderer, TurtleLegend}
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateSnapStructured}
import it.evadid.workbook.abstractions.{ElementId, InteractionEditorLabel}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{RecreateShapeGrader, TurtleDrawingScenes, TurtleScene}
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

  /** A drawing source: a turtle graphic (beneath what a program draws from `entry`, as steps frame it), known once
    * a sample solution ran where it is a recreate-shape target
    * ([[it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeTarget]]), an image, or what a program draws.
    */
  enum ResolvedDrawing {
    case Graphic(graphic: Future[TurtleGraphic], entry: ProgramEntry = ProgramEntry.start)
    case Image(image: Signal[LanguageMapContent.Image])
    case Drawn(program: ResolvedProgram)
  }

  /** Resolves sources for content shown in the line or editor of `own`, a programming exercise showing `ownAnswer`
    * (the bound answer, or a submitted one on the grading page), or outside any exercise. References name exercises of
    * the open workbook ([[it.evadid.workbook.elements.structure.ContentReferences]]), which checked them on loading; a
    * source that cannot be resolved (no workbook open) shows nothing. Programs are analysed by `forms`.
    */
  final case class Sources(fullInfo: FullInfo, own: Option[(ProgrammingExercise, Signal[ProgrammingState])] = None,
      forms: ProgramForms = PageWorkers.programForms) {
    private[DerivedContentView] def exercise(elementId: ElementId): Option[ProgrammingExercise] =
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
      case DrawingSource.Fixed(graphic) => Some(ResolvedDrawing.Graphic(Future.successful(graphic)))
      case DrawingSource.Localized(id) => Some(ResolvedDrawing.Image(fullInfo.signals.contentSignal(id).map(LanguageMapContent.Image.of)))
      case DrawingSource.TargetOf(elementId, testId) => exercise(elementId).flatMap(_.shapeGrader(testId))
        .flatMap(grader => grader.targetDrawing(fullInfo.workbookContextInformation)
          .map(ResolvedDrawing.Graphic(_, grader.entry)))
      case DrawingSource.DrawnBy(program) => this.program(program).map(ResolvedDrawing.Drawn(_))
    }

    /** The recreate-world grader `testId` of the exercise `elementId`. */
    def worldGrader(elementId: ElementId, testId: String): Option[RecreateWorldGrader] = exercise(elementId).flatMap(_.worldGrader(testId))

    /** The world of `source`: a start at once, a grader's target once its sample solution ran where it has one. */
    def world(source: WorldSource): Option[Future[RobotWorld]] = source match {
      case WorldSource.Fixed(world) => Some(Future.successful(world))
      case WorldSource.StartOf(elementId, testId) => worldGrader(elementId, testId).map(grader => Future.successful(grader.start))
      case WorldSource.TargetOf(elementId, testId) => worldGrader(elementId, testId).map(_.targetWorld(fullInfo.workbookContextInformation))
      case WorldSource.RunStart(elementId) => exercise(elementId).flatMap(_.startWorld).map(Future.successful)
    }

    /** A start world with the run that starts in it: a grader's, the exercise's own or, in a written world, one with that
      * world as its only input. All run as tests run them, so the steps and a test of one world show the same run. Steps
      * start from no target ([[ContentView.problems]]).
      */
    private[DerivedContentView] def start(source: WorldSource): Option[(RobotWorld, ProgramRunRequest)] = source match {
      case WorldSource.Fixed(world) => Some(world -> RecreateWorldGrader.runIn(world))
      case WorldSource.StartOf(elementId, testId) => worldGrader(elementId, testId).map(grader => grader.start -> grader.run)
      case WorldSource.RunStart(elementId) => exercise(elementId).flatMap(own => own.startWorld.map(_ -> ProgramRunRequest.graded().copy(inputs = own.inputs)))
      case WorldSource.TargetOf(_, _) => None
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
      case ContentView.Drawing(source, mark) => sources.drawing(source).map {
        case ResolvedDrawing.Graphic(graphic, _) => known(graphic)(board(fullInfo, _, mark, name))
        case ResolvedDrawing.Image(image) => HtmlImageElement(fullInfo, image).getDomElement()
        case ResolvedDrawing.Drawn(program) => StaticTurtleDrawing(program.state, fullInfo.signals.messages, program.run, sources.forms).getDomElement()
      }
      case ContentView.Comparison(actual, elementId, testId) => for {
        program <- sources.program(actual)
        test <- sources.exercise(elementId).flatMap(_.targetGrader(testId))
        shown <- test match {
          case shape: RecreateShapeGrader => shape.targetDrawing(fullInfo.workbookContextInformation).map(known(_)(target =>
            CompareShapePreview(fullInfo, program.state, target, shape.comparison, forms = sources.forms, entry = shape.entry).getDomElement()))
          case world: RecreateWorldGrader => Some(known(world.targetWorld(fullInfo.workbookContextInformation))(target =>
            CompareWorldPreview(fullInfo, sources.runs(program).latest(program.state, world.run), world, target, status, name)))
        }
      } yield shown
      case ContentView.Steps(source) => sources.program(source.program).flatMap(steps(sources, source, _, status))
      case ContentView.Console(program) => sources.program(program).flatMap(resolved =>
        resolved.exercise.map(exercise => console(fullInfo, exercise, resolved.state, sources.forms)))
      case ContentView.Data(program, dataView) => sources.program(program).map(resolved =>
        new ProgramDataPreview(resolved.state, dataView, sources.runs(resolved), id => fullInfo.signals.textSignal(id), status).getDomElement())
      case ContentView.NumberBars(list, operation) => Some(NumberBars(list, operation, name))
      case ContentView.World(source) => sources.world(source).map(known(_)(RobotWorldPicture(_, name)))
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

  /** A turtle graphic's board with what `mark` makes stand out, a step of it with its legend. A graphic that cannot be
    * drawn leaves it empty.
    */
  private def board(fullInfo: FullInfo, graphic: TurtleGraphic, mark: Option[DrawingMark], name: Signal[String]): Element = {
    def drawn(scene: TurtleScene): Element = TurtleJsxGraphRenderer.render(scene, name, fullInfo.signals.textSignal(TurtleJsxGraphRenderer.ResetViewLabel))

    (mark, graphic) match {
      case (Some(DrawingMark.Step(step, template)), TurtleGraphic.TurtleGraphicProgram(commands)) =>
        val scene = TurtleScene.step(commands, step, template)
        div(cls := "turtle-step", drawn(scene), TurtleLegend(Val(TurtleLegend.steps(scene)), id => fullInfo.signals.textSignal(id), single = true))
      // Only commands have steps ([[ContentView.problems]]).
      case (Some(DrawingMark.Step(_, _)), _) => div(cls := "derived-content__board")
      case (Some(DrawingMark.Line(index)), _) => div(cls := "derived-content__board", TurtleDrawingScenes.highlightedLineScene(graphic, index).toOption.map(drawn))
      case (None, _) => div(cls := "derived-content__board", TurtleDrawingScenes.targetScene(graphic).toOption.map(drawn))
    }
  }

  /** What `program`, resolved from `source`, does step by step. */
  private def steps(sources: Sources, source: StepSource, program: ResolvedProgram, status: LatestResultStatus.Labels): Option[Element] = {
    val fullInfo = sources.fullInfo
    source match {
      case StepSource.Drawing(_, frame) =>
        def drawing(template: Option[TurtleGraphic], run: ProgramRunRequest): Element = {
          // The analysis, which shows what else the page draws of the program, runs it.
          val latest = LoadableSignals.latestResultOf(program.state, PreviewRuns.restingDelay.toMillis.toInt)(sources.forms.analysis(_, run).map(_.previewRun))
          StepsView(fullInfo, latest, latest.map(result => StepSequence.Drawing.of(result.value, template)),
            status, source.opensAtEnd).getDomElement()
        }

        Some(frame.flatMap(sources.graphic).fold(drawing(None, program.run))(target =>
          known(target.graphic)(graphic => drawing(Some(graphic), ProgramRunRequest(target.entry)))))
      case StepSource.NumberList(_, view) => view.startingList.map { list =>
        val latest = sources.runs(program).latest(program.state, view.run)
        val includesReads = Var(false)
        val sequence = latest.combineWith(includesReads.signal).map((result, reads) => StepSequence.NumberList.of(result.value, list, reads))
        StepsView(fullInfo, latest, sequence, status, source.opensAtEnd, Some(listOptions(fullInfo, includesReads, sequence, status))).getDomElement()
      }
      case StepSource.World(_, start) => sources.start(start).map { (world, run) =>
        val latest = sources.runs(program).latest(program.state, run)
        StepsView(fullInfo, latest, latest.map(result => StepSequence.World.of(result.value, world)), status, source.opensAtEnd,
          failed = InteractionEditorLabel.RobotWorld("Stopped"), limit = InteractionEditorLabel.RobotWorld("Limit")).getDomElement()
      }
    }
  }

  /** Whether the steps of a list include its reads, and how often the run swapped, set and read. */
  private def listOptions(fullInfo: FullInfo, includesReads: Var[Boolean], steps: Signal[StepSequence.NumberList],
      status: LatestResultStatus.Labels): Element =
    div(cls := "step-panel__footer",
      label(cls := "step-panel__toggle",
        input(typ := "checkbox", checked <-- includesReads.signal, onChange.mapToChecked --> includesReads.writer),
        span(child.text <-- fullInfo.signals.textSignal(InteractionEditorLabel.SortSteps("ShowReads")))),
      span(cls := "step-panel__stats", child.text <-- steps.combineWith(status.messages).map((shown, message) => message(shown.counts))))

  /** The console of `exercise`'s run, which Eva's program output tab shares: what Run executes is `answer` itself. */
  private def console(fullInfo: FullInfo, exercise: ProgrammingExercise, answer: Signal[ProgrammingState], forms: ProgramForms): Element = {
    val labels = EvaEditorLabels.fromContent(fullInfo.signals.textSignal, fullInfo.signals.messages)
    val run = ProgramRunState.shown(ProgramRunState.of(answer, Val(Some(Seq.empty[StructurePath])), Val(Consequence.Unchanged), forms), labels)
    // Eva's colours, without its shell.
    div(cls := "editor-appearance", ProgramTraceSource.of(fullInfo.interactions, exercise, fullInfo.loggerSystemInfo.uiAndDomLogger,
      fullInfo.homepage.structureEditorConfig.runnerVar).map(ProgrammingExecutionPanel(run, labels.execution, _).getDomElement()))
  }
}
