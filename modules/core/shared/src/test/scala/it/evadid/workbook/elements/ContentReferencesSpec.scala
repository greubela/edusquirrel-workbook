package it.evadid.workbook.elements

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeTarget

import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContentId}
import it.evadid.workbook.elements.{ContentView, DrawingSource, ProgramSource, StepSource, WorkbookContent, WorldSource}
import it.evadid.workbook.elements.WorkbookContent.DerivedContent
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement}
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.programming.{ExercisePreviews, ProgrammingExercise}
import it.evadid.workbook.interactions.programming.programmingExerciseRobot.{RecreateWorldGrader, WorldTarget}
import it.evadid.vm.execution.robot.{Heading, RobotPosition, RobotWorld}
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.vm.state.ProgrammingStateSnapStructured
import munit.FunSuite

class ContentReferencesSpec extends FunSuite {
  private def label(name: String) = WorkbookContent(LanguageMapContentId(s"test/$name"))

  private val square = TurtleGraphic(Seq.fill(4)(Seq(TurtleCommand.Forward(60.0), TurtleCommand.Left(90.0))).flatten)
  private val shape = ProgrammingExercise.recreateTurtleShape(ElementId("shape"), ProgrammingStateSnapStructured.mini, ShapeTarget.Drawing(square))
  private val free = ProgrammingExercise.free(ElementId("free"))

  private def display(id: String, view: ContentView) = ContentDisplay(ElementId(id), DerivedContent(label(id), view))

  private def workbook(elements: WorkbookElement*) = Workbook(WorkbookId("references"), WorkbookMetadata(Set.empty, Set.empty,
    LanguageMapContentId("test/title"), LanguageConfig(List(English))),
    Seq(WorkbookSection(ElementId("first"), WorkbookSectionMetadata(LanguageMapContentId("test/first")), Seq(shape, free)),
      WorkbookSection(ElementId("second"), WorkbookSectionMetadata(LanguageMapContentId("test/second")), elements)))

  test("derived content refers to the answers and targets of programming exercises of its own workbook") {
    val loaded = workbook(display("comparison", ContentView.Comparison(ProgramSource.AnswerOf(ElementId("free")), ElementId("shape"), "shape-grader")),
      display("steps", ContentView.Steps(StepSource.Drawing(ProgramSource.AnswerOf(ElementId("shape")), Some(DrawingSource.Fixed(square))))))
    assertEquals(loaded.contentReferences.exercise(ElementId("free")), Some(free))
    assertEquals(loaded.contentReferences.target(ElementId("shape"), "shape-grader"), shape.shapeGraders.headOption)
    assertEquals(loaded.contentReferences.target(ElementId("free"), "free-grader"), None)
  }

  test("a workbook whose content refers to what it lacks, or shows what its view cannot, fails to load") {
    val failure = intercept[IllegalArgumentException](workbook(
      display("missing", ContentView.Program(ProgramSource.AnswerOf(ElementId("elsewhere")))),
      display("no-target", ContentView.Drawing(DrawingSource.TargetOf(ElementId("free"), "free-grader"))),
      display("own", ContentView.Drawing(DrawingSource.DrawnBy(ProgramSource.OwnAnswer))),
      display("compare-none", ContentView.Comparison(ProgramSource.AnswerOf(ElementId("free")), ElementId("free"), "free-grader")),
      display("console", ContentView.Console(ProgramSource.Fixed(ProgrammingStateSnapStructured.mini))),
      display("world-steps", ContentView.Steps(StepSource.World(ProgramSource.AnswerOf(ElementId("free")), WorldSource.TargetOf(ElementId("free"), "free-world")))),
      display("no-world", ContentView.World(WorldSource.RunStart(ElementId("free"))))))
    Seq("missing: no programming exercise elsewhere", "no-target: no programming exercise free with the target shape free-grader",
      "own: only a programming exercise's previews show its own answer", "compare-none: no programming exercise free with the target test free-grader",
      "console: a console runs an exercise's answer", "world-steps: robot steps start from a start world",
      "no-world: no programming exercise free whose runs start in a robot world").foreach(problem => assert(failure.getMessage.contains(problem), failure.getMessage))
  }

  test("an exercise's previews and its shape tests' views derive from its graders unless listed, and show its own answer") {
    val target = DrawingSource.TargetOf(ElementId("shape"), "shape-grader")
    val comparison = ContentView.Comparison(ProgramSource.OwnAnswer, ElementId("shape"), "shape-grader")
    assertEquals(shape.overviewPreviews.map(_.view), Seq(comparison))
    assertEquals(shape.sidePreviews.map(_.view), Seq(ContentView.Drawing(target)))
    assertEquals(free.sidePreviews, Nil)
    val shapeViews = shape.shapeGraders.map(shape.testViews)
    assertEquals(shapeViews.flatMap(_.visualisations.map(_.view)), Seq(comparison))
    assertEquals(shapeViews.flatMap(_.outputs.map(_.view)), Seq(ContentView.Steps(StepSource.Drawing(ProgramSource.OwnAnswer, Some(target))),
      ContentView.Console(ProgramSource.OwnAnswer)))
    assertEquals(free.overviewPreviews.map(_.view), Seq(ContentView.Drawing(DrawingSource.DrawnBy(ProgramSource.OwnAnswer))))
    val world = RobotWorld(1, 1, 1, RobotPosition(0, 0, Heading.East), Vector(Vector(0)), Vector(Vector(false)), Vector(Vector(false)))
    val robot = free.copy(elementId = ElementId("robot"), inputs = RecreateWorldGrader.inputs(world))
    val steps = ContentView.Steps(StepSource.World(ProgramSource.OwnAnswer, WorldSource.RunStart(ElementId("robot"))))
    assertEquals(robot.overviewPreviews.map(_.view), Seq(steps))
    assertEquals(workbook(robot).contentReferences.problems, Nil)
    val task = ProgrammingExercise.recreateRobotWorld(ElementId("task"), ProgrammingStateSnapStructured.mini, Seq(world -> WorldTarget.Fixed(world)))
    val worldComparison = ContentView.Comparison(ProgramSource.OwnAnswer, ElementId("task"), "task-world-1")
    assertEquals(task.overviewPreviews.map(_.view), Seq(worldComparison))
    val worldViews = task.worldGraders.map(task.testViews)
    assertEquals(worldViews.map(views => (views.visualisations.map(_.view), views.outputs.map(_.view))), Seq((Seq(worldComparison),
      Seq(ContentView.Steps(StepSource.World(ProgramSource.OwnAnswer, WorldSource.StartOf(ElementId("task"), "task-world-1")))))))
    assertEquals(workbook(task).contentReferences.problems, Nil)
    val shownAnswer = ProgramSource.Fixed(ProgrammingStateSnapStructured.mini)
    assertEquals(robot.answerContent(ProgrammingStateSnapStructured.mini).collect { case content: DerivedContent => content.view }.lastOption,
      Some(steps.answeredBy(shownAnswer)))
    val console = DerivedContent(label("console"), ContentView.Console(ProgramSource.OwnAnswer))
    val listed = free.copy(elementId = ElementId("listed"), previews = ExercisePreviews.Listed(Seq(console), Nil))
    assertEquals((listed.overviewPreviews, listed.sidePreviews), (Seq(console), Nil))
    val templateOnly = shape.copy(previews = ExercisePreviews.Listed(shape.sidePreviews, shape.overviewPreviews))
    assertEquals(Seq(shape, free, listed, templateOnly, task).map(_.lineShowsDrawing), Seq(true, true, false, false, false))
    assertEquals(workbook(listed).contentReferences.problems, Nil)
  }
}
