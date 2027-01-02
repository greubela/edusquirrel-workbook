package it.evadid.workbook.interactions.programming

import it.evadid.core.util.error.SerializedException

import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgramDataTestGrader
import it.evadid.vm.execution.{ModuleInputs, ProgramEntry}
import it.evadid.vm.execution.turtle.{TurtleCommand, TurtleGraphic}

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.elements.{ContentView, ProgramSource, StepSource, TestViews, WorkbookContent, WorldSource}
import it.evadid.workbook.interactions.programming.programmingExerciseRobot.{RecreateWorldGrader, WorldTarget}
import it.evadid.vm.execution.robot.RobotWorld
import it.evadid.vm.modules.RobotFunctionality
import it.evadid.workbook.elements.DrawingSource.{DrawnBy, TargetOf}
import it.evadid.workbook.elements.ProgramSource.OwnAnswer
import it.evadid.workbook.elements.WorkbookContent.DerivedContent
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.workbook.abstractions.{ElementId, InteractionEditorLabel, WorkbookElement, WorkbookInteractionElement, WorkbookLabel}
import it.evadid.workbook.abstractions.InteractionFormat.ProgrammingExerciseFormat
import it.evadid.workbook.abstractions.grading.{GradingImportance, WorkbookInteractionGrader}
import it.evadid.workbook.abstractions.grading.GradingImportance.REQUIRED_TEST
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.*
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.{SortListTests, SortingMethod}
import it.evadid.vm.execution.ProgramValue
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateSnapStructured}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}
import upickle.default.*

/** One answer, editor, feedback pipeline and persisted history for programming tasks in every language.
  * Configuration controls what the palette offers, what the permissions grader accepts and which parts of the starting
  * program may change or must be kept ([[ProtectedFunctionsGrader]]); it never rewrites an answer.
  * The deployed recreate-shape format remains the history contract, including its answer and grader reference codecs.
  * `previews` are what the workbook line and Eva's side panel show of the answer ([[ExercisePreviews]]).
  * `inputs` are what the answer reads when the learner runs or debugs it and in the previews of such a run: the lines
  * `input()` takes, the world a robot starts in. Tests, and the previews showing what a test judges, have inputs of
  * their own.
  */
final case class ProgrammingExercise(
    override val elementId: ElementId,
    initProgram: ProgrammingState,
    editorConfig: ProgrammingEditorConfig = ProgrammingEditorConfig(),
    graders: ProgrammingGraders = ProgrammingGraders(),
    instructionText: Option[LanguageMapContentId] = None,
    dataView: Option[ExerciseDataView] = None,
    providedProject: Option[String] = None,
    previews: ExercisePreviews = ExercisePreviews.FromGraders,
    inputs: ModuleInputs = ModuleInputs.none
) extends WorkbookInteractionElement[ProgrammingExerciseFormat.type] {
  require(providedProject.isEmpty || editorConfig.readOnly, "A provided project must be opened read-only.")
  editorConfig.allowedChanges.named.foreach(function => require(
    AllowedChanges.definitions(initProgram.toBeExpression.expression).exists(_.signature.reference == function),
    s"The starting program does not define ${AllowedChanges.label(function)}."))
  override val defaultValue = initProgram
  /** Read from the starting program, hence only once something asks for the checks: building a workbook reads no program
    * ([[AllowedChanges]] of named functions aside, which are looked up at once).
    */
  override lazy val gradingElements: Seq[ProgrammingTestGrader] =
    if editorConfig.readOnly then graders.availableGraders
    else graders.availableGraders ++ CommandUsageGrader.forLimits(elementId, editorConfig.maxCommandUsage) :+
      // Restricted language constructs guide the learner; a program using others still solves the task.
      ProgrammingPermissionsGrader(editorConfig, elementId.text + "-permissions", GradingImportance.OPTIONAL_TEST) :++
      Option.when(editorConfig.allowedChanges.restricts || editorConfig.keepGivenFunctions &&
        editorConfig.allowedChanges.givenIn(initProgram.toBeExpression.expression).nonEmpty)(
        ProtectedFunctionsGrader(editorConfig.allowedChanges, initProgram, elementId.text + "-protected",
          keepGivenFunctions = editorConfig.keepGivenFunctions))
  override val annotationElements = ProgramTraceAnnotator.all(inputs)
  // Palette and protection diagnostics are not task-completion evidence: a valid program alone does not solve a task.
  override lazy val scaffoldingElements = graders.copy(availableGraders = gradingElements.filterNot {
    case _: ProgrammingPermissionsGrader | _: ProtectedFunctionsGrader => true
    case _ => false
  }).scaffoldersFor(defaultValue)
  override lazy val childrenOfThisElement: Seq[WorkbookElement] = Nil
  override val associatedFactory = ProgrammingExercise.factory

  /** The graders whose targets the exercise's answer recreates, in order, each from its own entry: the first is the
    * exercise's shape, which its line compares with. [[DrawingSource.TargetOf]] and [[ContentView.Comparison]] refer to one by its test ID. A free
    * drawing ([[ShapeTarget.AnyDrawing]]) has no target.
    */
  lazy val shapeGraders: Seq[RecreateShapeGrader] = graders.availableGraders.collect {
    case grader: RecreateShapeGrader if grader.target.hasDrawing => grader
  }

  /** The shape grader `testId` ([[shapeGraders]]). */
  def shapeGrader(testId: String): Option[RecreateShapeGrader] = shapeGraders.find(_.testId == testId)

  /** The world the robot starts in when the learner runs the answer ([[inputs]]); none unless it is a robot task. */
  def startWorld: Option[RobotWorld] = inputs.world(RobotFunctionality.moduleName)

  /** The graders whose robot worlds the exercise's answer recreates, in order, one per start world. A [[it.evadid.workbook.elements.WorldSource]] and
    * [[ContentView.Comparison]] refer to one by its test ID.
    */
  lazy val worldGraders: Seq[RecreateWorldGrader] = graders.availableGraders.collect { case grader: RecreateWorldGrader => grader }

  /** The world grader `testId` ([[worldGraders]]). */
  def worldGrader(testId: String): Option[RecreateWorldGrader] = worldGraders.find(_.testId == testId)

  /** The test `testId` whose target the answer recreates, a shape ([[shapeGraders]]) or a robot world ([[worldGraders]]):
    * what a [[ContentView.Comparison]] compares with.
    */
  def targetGrader(testId: String): Option[RecreateShapeGrader | RecreateWorldGrader] = shapeGrader(testId).orElse(worldGrader(testId))

  /** How the answer changes the start world of `grader`. */
  private def worldSteps(grader: RecreateWorldGrader): DerivedContent = preview(InteractionEditorLabel.RobotWorld("Steps"),
    ContentView.Steps(StepSource.World(OwnAnswer, WorldSource.StartOf(elementId, grader.testId))))

  private def preview(label: LanguageMapContentId, view: ContentView) = DerivedContent(WorkbookContent(label), view)

  /** The answer against the target of `grader`, run as the grader runs it. */
  private def comparison(grader: RecreateShapeGrader | RecreateWorldGrader): DerivedContent = preview(InteractionEditorLabel.ProgrammingEditor("GradingPanel"),
    ContentView.Comparison(OwnAnswer, elementId, grader.testId))

  /** The previews derived from the exercise: in the line its answer against its first target, a shape or else a robot
    * world, else how it changes the robot's world ([[startWorld]]), else its drawing; beside Eva, with the task, that
    * shape alone, or the first robot world's start and target, and its data. What its tests show of the answer is theirs
    * ([[testViews]]).
    */
  lazy val previewsFromGraders: ExercisePreviews.Listed =
    ExercisePreviews.Listed(
      Seq(shapeGraders.headOption.map(comparison).orElse(worldGraders.headOption.map(comparison)).orElse(startWorld.map(_ =>
          preview(InteractionEditorLabel.RobotWorld("Steps"), ContentView.Steps(StepSource.World(OwnAnswer, WorldSource.RunStart(elementId))))))
        .getOrElse(preview(InteractionEditorLabel.ProgrammingEditor("TurtleOutput"), ContentView.Drawing(DrawnBy(OwnAnswer))))),
      shapeGraders.headOption.map(grader => preview(InteractionEditorLabel.ProgrammingEditor("Template"),
        ContentView.Drawing(TargetOf(elementId, grader.testId)))).toSeq ++
        worldGraders.headOption.toSeq.flatMap(grader => Seq(
          preview(InteractionEditorLabel.RobotWorld("Start"), ContentView.World(WorldSource.StartOf(elementId, grader.testId))),
          preview(InteractionEditorLabel.RobotWorld("Target"), ContentView.World(WorldSource.TargetOf(elementId, grader.testId))))) ++
        dataView.toSeq.map(view => preview(InteractionEditorLabel.ProgramData("Title"), ContentView.Data(OwnAnswer, view))))

  /** Each of the [[shapeGraders]] shows the answer against its target and how the answer draws from the grader's entry,
    * step by step, framed to also show the target; a test from the program's start also its console. Each of the
    * [[worldGraders]] shows the world the answer leaves against its target and how the answer changes the start world,
    * step by step. The shape, world and data tests name their entry; a unit test enters where its code says, which its
    * result reports.
    */
  override def testViews(grader: WorkbookInteractionGrader[?, ?]): TestViews = grader match {
    case shape: RecreateShapeGrader if shapeGraders.contains(shape) => TestViews(Seq(comparison(shape)),
      preview(InteractionEditorLabel.TurtleSteps("Title"), ContentView.Steps(StepSource.Drawing(OwnAnswer, Some(TargetOf(elementId, shape.testId))))) +:
        Option.when(shape.entry.isInstanceOf[ProgramEntry.Startup])(
          ExercisePreviews.console).toSeq, Some(shape.entry))
    case data: ProgramDataTestGrader => TestViews(Nil, Nil, Some(data.entry))
    case world: RecreateWorldGrader if worldGraders.contains(world) => TestViews(Seq(comparison(world)), Seq(worldSteps(world)), Some(world.entry))
    case _ => TestViews.none
  }

  private lazy val listedPreviews: ExercisePreviews.Listed = previews match {
    case ExercisePreviews.FromGraders => previewsFromGraders
    case listed: ExercisePreviews.Listed => listed
  }

  /** What the workbook line shows beside the program card, in order. */
  def overviewPreviews: Seq[DerivedContent] = listedPreviews.overview

  /** Whether the workbook line shows what the answer draws, itself or against a shape; it then also offers the drawing as
    * a file.
    */
  def lineShowsDrawing: Boolean = overviewPreviews.exists(preview => preview.view.drawnPrograms.contains(OwnAnswer) ||
    preview.view.match {
      case ContentView.Comparison(OwnAnswer, id, testId) => id == elementId && shapeGrader(testId).nonEmpty
      case _ => false
    })

  /** What Eva's side panel shows besides the task and the feedback, in order. */
  def sidePreviews: Seq[DerivedContent] = listedPreviews.side

  override def shownContents: Seq[WorkbookContent] = listedPreviews.overview ++ listedPreviews.side ++
    gradingElements.flatMap(grader => testViews(grader).visualisations ++ testViews(grader).outputs)

  /** The program, then what the line shows of it ([[overviewPreviews]]), as views of `answer`; a console, which runs
    * the exercise's current answer, is left out.
    */
  override def answerContent(answer: ProgrammingState): Seq[WorkbookContent] =
    (DerivedContent(WorkbookContent(WorkbookLabel.InteractionRow("Code")), ContentView.Program(OwnAnswer)) +: overviewPreviews)
      .map(preview => preview.copy(view = preview.view.answeredBy(ProgramSource.Fixed(answer))))
      .filter(_.view.problems.isEmpty)
}

object ProgrammingExercise {
  given ReadWriter[ProgrammingExercise] = WorkbookElement.subtypeCodec

  val defaultDependencies: Set[BeDependency] = Set(KnownDependencies.turtle, KnownDependencies.system)

  /** Empty Java class for exercises which begin in Java. Language choice is configuration, not an exercise subtype. */
  val defaultStartingProgram: ProgrammingState = ProgrammingState.fromRaw(
    "public class Main {\n  public static void main(String[] args) {\n  }\n}\n", Java)

  /** An exercise to recreate `target`; a target drawn by a sample solution is also the solution hints compare with. */
  def recreateTurtleShape(elementId: ElementId, initProgram: ProgrammingState, target: ShapeTarget,
      comparison: ShapeComparison = ShapeComparison(),
      editorConfig: ProgrammingEditorConfig = ProgrammingEditorConfig.beginnerTurtle,
      graders: ProgrammingGraders = ProgrammingGraders(),
      instructionText: Option[LanguageMapContentId] = None): ProgrammingExercise = {
    val checks = Seq(RecreateShapeGrader(target, REQUIRED_TEST, elementId.text + "-grader", comparison)) ++ graders.availableGraders
    ProgrammingExercise(elementId, initProgram.updateDependencies(_ ++ editorConfig.allowedDependencies.toSet), editorConfig,
      graders.copy(availableGraders = checks, hintTask = graders.hintTask.orElse(instructionText),
        sampleSolution = graders.sampleSolution.orElse(target.sampleSolution)), instructionText)
  }

  /** A robot task: the answer turns each start world into its target ([[RecreateWorldGrader]], one per world, tested
    * `<elementId>-world-<n>` from 1); a target left by a sample solution is also the solution hints compare with. The
    * learner's own runs start in the first world.
    */
  def recreateRobotWorld(elementId: ElementId, initProgram: ProgrammingState, worlds: Seq[(RobotWorld, WorldTarget)],
      editorConfig: ProgrammingEditorConfig = ProgrammingEditorConfig.robot,
      instructionText: Option[LanguageMapContentId] = None): ProgrammingExercise = {
    require(worlds.nonEmpty, "A robot task needs at least one world.")
    val checks = worlds.zipWithIndex.map { case ((start, target), index) => RecreateWorldGrader(s"${elementId.text}-world-${index + 1}", start, target) }
    ProgrammingExercise(elementId, initProgram.updateDependencies(_ ++ editorConfig.allowedDependencies.toSet), editorConfig,
      ProgrammingGraders(checks, hintTask = instructionText, sampleSolution = worlds.flatMap(_._2.sampleSolution).headOption), instructionText,
      inputs = RecreateWorldGrader.inputs(worlds.head._1))
  }

  def free(elementId: ElementId, editorConfig: ProgrammingEditorConfig = ProgrammingEditorConfig.allLibraries,
      graders: ProgrammingGraders = ProgrammingGraders()): ProgrammingExercise =
    ProgrammingExercise(elementId, ProgrammingStateSnapStructured.mini.updateDependencies(_ ++ editorConfig.allowedDependencies.toSet),
      editorConfig, graders)

  def java(elementId: ElementId, initProgram: ProgrammingState = defaultStartingProgram,
      graders: ProgrammingGraders = ProgrammingGraders(),
      instructionText: Option[LanguageMapContentId] = None, dataView: Option[ExerciseDataView] = None,
      editorConfig: ProgrammingEditorConfig = ProgrammingEditorConfig.java,
      previews: ExercisePreviews = ExercisePreviews.FromGraders): ProgrammingExercise =
    ProgrammingExercise(elementId, initProgram.updateDependencies(_ ++ editorConfig.allowedDependencies.toSet), editorConfig,
      graders, instructionText, dataView, previews = previews)

  /** A free drawing, such as a design made in TurtleStitch and uploaded: it passes once the turtle draws anything
    * ([[ShapeTarget.AnyDrawing]]), and its line shows only the answer's drawing, as there is no target.
    */
  def freeDrawing(elementId: ElementId, editorConfig: ProgrammingEditorConfig = ProgrammingEditorConfig.allLibraries,
      instructionText: Option[LanguageMapContentId] = None): ProgrammingExercise =
    ProgrammingExercise(elementId, ProgrammingStateSnapStructured.empty.updateDependencies(_ ++ editorConfig.allowedDependencies.toSet),
      editorConfig, ProgrammingGraders(Seq(RecreateShapeGrader(ShapeTarget.AnyDrawing, REQUIRED_TEST,
        elementId.text + "-grader"))), instructionText)

  /** A sorting exercise: the program defines `sortFunction`, which sorts the list it receives ascending ([[SortListTests]]
    * holds one test per entry of `testLists`); the line and Eva's side panel replay its list operations on `exampleList`
    * step by step.
    */
  def sortList(elementId: ElementId, initProgram: ProgrammingState, sortFunction: String,
      exampleList: Seq[Int] = SortListTests.defaultExample, testLists: Seq[Seq[Int]] = SortListTests.defaultTestLists,
      method: SortingMethod = SortingMethod.AnyMethod, allowedLanguages: Seq[ProgrammingLanguage] = SortListTests.defaultLanguages,
      structureTests: Seq[ProgramStructureGrader] = Seq.empty, instructionText: Option[LanguageMapContentId] = None,
      dependencies: Seq[BeDependency] = SortListTests.defaultDependencies): ProgrammingExercise = {
    require(sortFunction.nonEmpty && sortFunction == sortFunction.trim, "A sorting exercise needs the name of its sort function.")
    require(testLists.nonEmpty, "A sorting exercise needs at least one test list.")
    val view = ExerciseDataView.NumberList(sortFunction, Seq(ProgramValue.NumberList(exampleList)))
    val steps = DerivedContent(WorkbookContent(InteractionEditorLabel.SortSteps("Title")), ContentView.Steps(StepSource.NumberList(OwnAnswer, view)))
    ProgrammingExercise(elementId, initProgram.updateDependencies(_ ++ dependencies.toSet),
      ProgrammingEditorConfig(allowedLanguages = allowedLanguages, allowedDependencies = dependencies),
      ProgrammingGraders(SortListTests.graders(elementId, sortFunction, testLists, method) ++ structureTests),
      instructionText, Some(view), previews = ExercisePreviews.Listed(Seq(steps), Seq(steps)))
  }

  /** A provided project opens read-only, with its output and original XML download. */
  def exploreProject(elementId: ElementId, projectPathRelToResources: String): ProgrammingExercise =
    ProgrammingExercise(elementId, ProgrammingStateSnapStructured.empty.updateDependencies(_ ++ KnownDependencies.libraries),
      editorConfig = ProgrammingEditorConfig.allLibraries.copy(readOnly = true),
      providedProject = Some(projectPathRelToResources))

  val factory: WorkbookElementFactory[ProgrammingExercise] = new WorkbookElementFactory.SimpleWorkbookElementFactory[ProgrammingExercise] {
    override protected val constructorFieldOrder = List("elementId", "initProgram", "editorConfig", "graders", "instructionText", "dataView", "providedProject", "previews", "inputs")

    override def finishSerialization(base: WorkbookElementSerializable, element: ProgrammingExercise): WorkbookElementSerializable =
      base.withElementAddedAs("initProgram", element.initProgram)
        .withElementAddedAs("editorConfig", element.editorConfig)
        .withElementAddedAs("graders", element.graders)
        .withElementAddedAs("instructionText", element.instructionText)
        .withElementAddedAs("dataView", element.dataView)
        .withElementAddedAs("providedProject", element.providedProject)
        .withElementAddedAs("previews", element.previews)
        .withElementAddedAs("inputs", element.inputs)

    override def finishDeserialization(element: WorkbookElementSerializable): Either[SerializedException, ProgrammingExercise] =
      for {
        initProgram <- element.getElementAs[ProgrammingState]("initProgram")
        editorConfig <- element.getElementAs[ProgrammingEditorConfig]("editorConfig")
        graders <- element.getElementAs[ProgrammingGraders]("graders")
        instructionText <- element.getElementAs[Option[LanguageMapContentId]]("instructionText")
        dataView <- element.getElementAs[Option[ExerciseDataView]]("dataView")
        providedProject <- element.getElementAs[Option[String]]("providedProject")
        previews <- element.getElementAs[ExercisePreviews]("previews")
        inputs <- element.getElementAs[ModuleInputs]("inputs")
      } yield ProgrammingExercise(element.elementId, initProgram, editorConfig, graders, instructionText, dataView, providedProject, previews, inputs)
  }
}
