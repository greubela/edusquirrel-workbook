package it.evadid.workbook.content

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.elements.{ContentView, DrawingSource, ProgramSource}

import it.evadid.workbook.interactions.programming.{ExercisePreviews, ProgramStructure, ProgrammingEditorConfig, ProgrammingExercise, ProgrammingGraders}
import it.evadid.vm.code.defining.BeReference
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.interactions.programming.findLine.FindLineProgrammingExercise
import it.evadid.workbook.interactions.assignment.AssignmentInteraction
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.elements.WorkbookContent.DerivedContent
import it.evadid.workbook.interactions.predictRun.PredictRunInteraction
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{ProgramStructureGrader, ProgramStructureRequirement, RecreateShapeGrader, ShapeTarget}
import it.evadid.workbook.abstractions.grading.{GradingImportance, NumberMode}
import it.evadid.vm.execution.{ProgramEntry, ProgramValue}
import it.evadid.vm.execution.turtle.TurtleGraphic

import it.evadid.core.datastructures.language.LanguageConfig

import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.session.user.User
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement}
import it.evadid.workbook.elements.structure.{ExerciseSelection, Workbook, WorkbookSection}
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.elements.structure.ExerciseContainer
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.interactions.basic.LabeledCheckboxInteraction
import it.evadid.workbook.interactions.basic.NumberInteraction

case class CreateEmbroideryWorkbook() extends WorkbookFactory {

  override val languages: LanguageConfig = LanguageConfig(
    availableHumanLanguages = Seq(German, English, Spanish, French, Ukrainian, Danish, Turkish),
    availableProgrammingLanguages = Seq(SnapLanguage, Python, Java),
    defaultProgrammingLanguage = Some(SnapLanguage))

  override val workbookId: WorkbookId = WorkbookId("EmbroideryWorkbook") // todo: Lang map should automatically prefix this

  override def preloadsTurtle: Boolean = true

  override lazy val createWorkbook: Workbook = {
    workbook(key("workbookTitle"),
      List(
        introSection,
        firstSection,
        secondSection,
        thirdSection,
        fourthSection,
        fifthSection,
        sixthSection,
        stitchSection,
        finalSection
      ),
      User.AndreGreubel
    )
  }

  private def createExploreExerciseDownloadInteraction(id: ElementId, filename: String): WorkbookElement = {
    val fileRelToResources = "workbookresources/embroidery/existingProjects/" + filename + ".xml"
    ProgrammingExercise.exploreProject(id, fileRelToResources)
  }

  /** The pattern `shape` ([[EmbroideryTargets.shape]]) to program with own blocks and counting loops. */
  private def countingPattern(id: String, shape: String): ProgrammingExercise =
    ProgrammingExercise.recreateTurtleShape(ElementId(id), EmbroideryExplorations.program("").toSnapStructured, ShapeTarget.Drawing(EmbroideryTargets.shape(shape)),
      editorConfig = EmbroideryExplorations.editorConfig, graders = ProgrammingGraders(Seq(ProgramStructureGrader(
        ProgramStructureRequirement.UsesLoop, id + "-loop", key("repeatRequired")))),
      instructionText = Some(key("recreateShapeWithCountingTask")))

  private def squareExercise(id: String, instruction: String, withRepeat: Boolean): ProgrammingExercise = {
    val rules = ProgrammingEditorConfig(
      allowedDependencies = Seq(KnownDependencies.turtle, KnownDependencies.system),
      allowedStructures = if withRepeat then Set(ProgramStructure.Repeat) else Set.empty,
      allowedCommands = Some(Set("forward", "turnLeft").map(BeReference.turtle) ++ ProgrammingEditorConfig.consoleOutput),
      newStructures = if withRepeat then Set(ProgramStructure.Repeat) else Set.empty)
    val start = ProgrammingState.fromRaw(
      "public class Main { public static void main(String[] args) { Turtle.forward(100); Turtle.turnLeft(90); Turtle.forward(100); } }",
      Java, Set(KnownDependencies.turtle)).toSnapStructured
    val target = ShapeTarget.Drawing(TurtleGraphic(Seq.fill(4)(Seq(TurtleCommand.Forward(100.0), TurtleCommand.Left(90.0))).flatten))
    val instructionId = key(instruction)
    val checks = Option.when(withRepeat)(ProgramStructureGrader(
      ProgramStructureRequirement.UsesLoop, id + "-repeat", key("repeatRequired"))).toSeq
    ProgrammingExercise.recreateTurtleShape(ElementId(id), start, target, editorConfig = rules,
      graders = ProgrammingGraders(checks), instructionText = Some(instructionId))
  }

  /** A matching of Python `programs`, numbered 1, 2, 3 in display order, to the drawings of `drawings`, lettered A, B,
    * C; `expected` gives each program's drawing.
    */
  private def matching(id: String, programs: Seq[String], drawings: Seq[String], expected: Seq[Int]): AssignmentInteraction = {
    val shownPrograms = programs.zipWithIndex.map { (code, position) =>
      WorkbookContent.DerivedContent(WorkbookContent(key(s"matchingProgram${position + 1}")),
        ContentView.Program(ProgramSource.Fixed(EmbroideryExplorations.program(code))))
    }
    val shownDrawings = drawings.zip(Seq("A", "B", "C")).map { (code, letter) =>
      WorkbookContent.DerivedContent(WorkbookContent(key("matchingDrawing" + letter)), ContentView.Drawing(
        DrawingSource.DrawnBy(ProgramSource.Fixed(EmbroideryExplorations.program(code)))))
    }
    AssignmentInteraction.matching(ElementId(id), Some(key("matchingInstruction")), shownPrograms, shownDrawings, Some(expected))
  }

  private def manualPolygon(corners: Int): String = s"turtle.forward(80)\nturtle.left(${360 / corners})\n" * corners

  /** Two programs draw the pentagon, the one without a loop beside the one with it; the square tells them apart. */
  private def polygonMatching: AssignmentInteraction =
    matching("embroidery-polygon-loops",
      Seq(manualPolygon(5), "for _ in range(5):\n    turtle.forward(80)\n    turtle.left(72)\n", manualPolygon(4)),
      Seq(manualPolygon(4), manualPolygon(5)), Seq(1, 1, 0))

  private val towerSquare = "for _ in range(4):\n    turtle.forward(25)\n    turtle.left(90)\n"

  /** `count` squares of side 25, each followed by `step`. */
  private def tower(count: Int, step: String): String =
    s"for _ in range($count):\n" + (towerSquare + step).linesIterator.map("    " + _).mkString("\n") + "\n"

  private def moveUp(distance: Double) = s"turtle.left(90)\nturtle.penup()\nturtle.forward($distance)\nturtle.pendown()\nturtle.right(90)\n"

  /** Two squares stacked by a loop or without one, twice as far apart, and a half-overlapping distractor. */
  private def spacingMatching: AssignmentInteraction =
    matching("embroidery-tower-spacing",
      Seq(tower(2, moveUp(25)), (towerSquare + moveUp(25)) * 2, tower(2, moveUp(50))),
      Seq(tower(2, moveUp(25)), tower(2, moveUp(50)), tower(2, moveUp(12.5))), Seq(0, 0, 1))

  /** Five squares turned by 9 degrees each: as a curved tower, as a fan around one corner and as a straight tower. */
  private def rotationMatching: AssignmentInteraction = {
    val curved = tower(5, moveUp(25) + "turtle.left(9)\n")
    val fan = tower(5, "turtle.left(9)\n")
    val parallel = tower(5, "turtle.left(99)\nturtle.penup()\nturtle.forward(25)\nturtle.pendown()\nturtle.right(9)\nturtle.right(90)\n")
    matching("embroidery-tower-rotation", Seq(curved, fan, parallel), Seq(fan, parallel, curved), Seq(2, 0, 1))
  }

  /** An M of four 100-step lines, standing on its left foot; its second line is the first that goes down. */
  private def mFindLineExercise: FindLineProgrammingExercise =
    FindLineProgrammingExercise(ElementId("embroidery-find-line-m"), EmbroideryExplorations.program(
      "turtle.left(90)\nturtle.forward(100)\nturtle.right(150)\nturtle.forward(100)\n" +
        "turtle.left(120)\nturtle.forward(100)\nturtle.right(150)\nturtle.forward(100)\n"), lineIndex = 1)

  private def diagonalTowerRules(newCommands: Set[String]) = ProgrammingEditorConfig(
    allowedDependencies = Seq(KnownDependencies.turtle, KnownDependencies.system),
    allowedStructures = Set(ProgramStructure.Repeat),
    allowedCommands = Some(moves.map(BeReference.turtle) ++ ProgrammingEditorConfig.consoleOutput),
    newCommands = newCommands.map(BeReference.turtle))

  private def diagonalTowerExercise: ProgrammingExercise = {
    // Moving to the next square needs only the pen and moves, so the palette offers no operators.
    val start = EmbroideryExplorations.program(
      "for _ in range(5):\n    for _ in range(4):\n        turtle.forward(50)\n        turtle.left(90)\n").toSnapStructured
    val square = Seq.fill(4)(Seq(TurtleCommand.Forward(50.0), TurtleCommand.Left(90.0))).flatten
    // Half a side along each axis puts the next origin at the previous square's centre (45 degrees).
    val toCentre = Seq(TurtleCommand.PenUp, TurtleCommand.Forward(25.0), TurtleCommand.Left(90.0),
      TurtleCommand.Forward(25.0), TurtleCommand.Right(90.0), TurtleCommand.PenDown)
    val target = ShapeTarget.Drawing(TurtleGraphic(Seq.fill(5)(square ++ toCentre).flatten))
    ProgrammingExercise.recreateTurtleShape(ElementId("embroidery-diagonal-tower"), start, target,
      editorConfig = diagonalTowerRules(Set("right", "penup", "pendown")),
      instructionText = Some(key("diagonalTowerInstruction")))
  }

  /** The outline of the diagonal tower: a staircase of 25-step stairs up its right side and down its left side. */
  private def outlineExercise: ProgrammingExercise = {
    val stairs =
      "    for _ in range(5):\n        turtle.forward(25)\n        turtle.left(90)\n        turtle.forward(25)\n        turtle.right(90)\n"
    val solution = "for _ in range(2):\n    turtle.forward(25)\n" + stairs + "    turtle.left(90)\n    turtle.forward(25)\n    turtle.left(90)\n"
    ProgrammingExercise.recreateTurtleShape(ElementId("embroidery-tower-outline"),
      EmbroideryExplorations.program("turtle.forward(50)\nturtle.left(90)\nturtle.forward(25)\n").toSnapStructured,
      ShapeTarget.SampleSolution(EmbroideryExplorations.program(solution)),
      editorConfig = diagonalTowerRules(Set.empty),
      instructionText = Some(key("outlineInstruction")))
  }

  /** A square and a star of twelve rays from its centre: two repetitions one after the other. The start draws the square's
    * first side and the first ray. No coordinate is negative, since Snap would show it with an operator, which the section
    * does not teach.
    */
  private def starSquareExercise: ProgrammingExercise = {
    def drawing(square: String, star: String): String = square + "turtle.penup()\nturtle.goto(100, 100)\nturtle.pendown()\n" + star

    recreateFromSolution("embroidery-star-square", "starSquareTask", drawing("turtle.forward(200)\n", "turtle.forward(170)\n"),
      drawing("for _ in range(4):\n    turtle.forward(200)\n    turtle.left(90)\n",
        "for _ in range(12):\n    turtle.forward(170)\n    turtle.forward(-170)\n    turtle.left(30)\n"),
      Set(ProgramStructure.Repeat), moves + "goto", newCommands = Set("goto"))
  }

  private def squareFlowerExercise: ProgrammingExercise = {
    val rules = ProgrammingEditorConfig(
      allowedDependencies = Seq(KnownDependencies.turtle, KnownDependencies.system),
      // Negative headings such as setheading(-45) are numbers, not operators.
      allowedStructures = Set(ProgramStructure.Repeat),
      allowedCommands = Some(Set("forward", "left", "right", "setheading", "goto", "clear")
        .map(BeReference.turtle) ++ ProgrammingEditorConfig.consoleOutput),
      newCommands = Set("setheading", "clear").map(BeReference.turtle))
    val start = EmbroideryExplorations.program(
      "turtle.left(45)\nfor _ in range(4):\n    turtle.forward(100)\n    turtle.left(90)\n").toSnapStructured
    val square = Seq.fill(4)(Seq(TurtleCommand.Forward(100.0), TurtleCommand.Right(90.0))).flatten
    // Snap's directions 135 and 180 mean -45 and -90 in the shared mathematical heading convention.
    val petals = Seq.fill(6)(square :+ TurtleCommand.Right(60.0)).flatten
    val target = ShapeTarget.Drawing(TurtleGraphic(Seq(TurtleCommand.SetHeading(-45.0)) ++ petals ++
      Seq(TurtleCommand.SetHeading(-90.0), TurtleCommand.Forward(250.0))))
    ProgrammingExercise.recreateTurtleShape(ElementId("embroidery-square-flower"), start, target,
      editorConfig = rules, instructionText = Some(key("squareFlowerInstruction")))
  }

  /** Ten shapes after the flower as an optional deepening: each needs only what the section taught (moves, the pen,
    * `goto` and nested repetitions with whole-degree turns). Most come from the 365 daily turtle shapes.
    */
  private def flowerDeepening: ExerciseSelection = {
    def block(lines: String*): String = lines.map(_ + "\n").mkString

    def indent(code: String): String = code.linesIterator.map("    " + _ + "\n").mkString

    def repeat(times: Int, body: String): String = s"for _ in range($times):\n" + indent(body)

    def polygon(corners: Int, side: Int): String = repeat(corners, block(s"turtle.forward($side)", s"turtle.left(${360 / corners})"))

    def star(points: Int, angle: Int): String = repeat(points, block("turtle.forward(200)", s"turtle.right($angle)"))

    val tooth = block("turtle.left(90)", "turtle.forward(20)", "turtle.right(90)", "turtle.forward(20)", "turtle.right(90)", "turtle.forward(20)",
      "turtle.left(90)", "turtle.forward(20)")
    val twig = block("turtle.left(45)", "turtle.forward(30)", "turtle.forward(-30)", "turtle.right(90)",
      "turtle.forward(30)", "turtle.forward(-30)", "turtle.left(45)")
    val crystal = repeat(6, repeat(3, "turtle.forward(40)\n" + twig) + block("turtle.forward(30)", "turtle.forward(-150)", "turtle.left(60)"))
    // A Greek key between two border lines: each key is a 50-step base and a hook; the pen is up whenever it goes back.
    val borders = block("turtle.penup()", "turtle.goto(0, -10)", "turtle.pendown()", "turtle.goto(350, -10)", "turtle.penup()", "turtle.goto(0, 60)", "turtle.pendown()",
      "turtle.goto(350, 60)", "turtle.penup()", "turtle.goto(0, 0)", "turtle.pendown()")
    val greekKey = block("turtle.forward(50)", "turtle.penup()", "turtle.forward(-40)", "turtle.pendown()", "turtle.left(90)", "turtle.forward(40)", "turtle.right(90)",
      "turtle.forward(30)", "turtle.right(90)", "turtle.forward(20)", "turtle.right(90)", "turtle.forward(10)", "turtle.right(90)", "turtle.forward(10)", "turtle.penup()",
      "turtle.right(90)", "turtle.forward(20)", "turtle.right(90)", "turtle.forward(30)", "turtle.left(90)", "turtle.pendown()")

    def shape(name: String, start: String, solution: String) = ExerciseSelection.Choice(key(name + "Title"),
      recreateFromSolution("embroidery-deepening-" + name, name + "Task", start, solution, Set(ProgramStructure.Repeat),
        moves ++ Set("goto", "setheading")))

    ExerciseSelection(ElementId("embroidery-flower-deepening"), key("flowerDeepeningTitle"), 0, List(
      shape("pentagram", "turtle.forward(200)\n", star(5, 144)),
      shape("octagram", "turtle.forward(200)\n", star(8, 135)),
      shape("triangleRosette", polygon(3, 150), repeat(9, polygon(3, 150) + "turtle.left(40)\n")),
      shape("hexagonRosette", polygon(6, 60), repeat(12, polygon(6, 60) + "turtle.left(30)\n")),
      shape("pentagonRosette", polygon(5, 70), repeat(10, polygon(5, 70) + "turtle.left(36)\n")),
      shape("octagonRosette", polygon(8, 45), repeat(8, polygon(8, 45) + "turtle.left(45)\n")),
      shape("gear", tooth, repeat(10, tooth + "turtle.left(36)\n")),
      shape("meander", borders, borders + repeat(7, greekKey)),
      shape("starWreath", star(5, 144).replace("200", "70"),
        repeat(10, star(5, 144).replace("200", "70") + block("turtle.penup()", "turtle.forward(70)", "turtle.pendown()", "turtle.right(36)"))),
      shape("iceCrystal", "turtle.forward(40)\n", crystal)))
  }

  private lazy val firstSection: WorkbookSection = {
    WorkbookSection.titled(ElementId("Section1"),
      key("sec1Title"),
      List(
        ExerciseContainer(ElementId("first-shapes"), key("firstShapesTitle"), List(
          prompt("square-commands-instructions", "introSquareInstruction"),
          squareExercise("embroidery-square-commands", "introSquareInstruction", withRepeat = false),
          prompt("find-line-m-instructions", "mFindLineInstruction"),
          mFindLineExercise
        )),
        ExerciseContainer(ElementId("square-two-ways"), key("introSquareTitle"), List(
          prompt("square-repeat-instructions", "introRepeatInstruction"),
          squareExercise("embroidery-square-repeat", "introRepeatInstruction", withRepeat = true),
          polygonMatching,
          WorkbookContentChoiceInteraction.of(ElementId("embroidery-repeat-benefits"), key("repeatBenefitsQuestion"),
            Seq("repeatBenefitTyping", "repeatBenefitChanges", "repeatBenefitReadable", "repeatBenefitSpeed",
              "repeatBenefitCount").map(key), multiple = true, expected = Some(Seq(0, 1, 2, 4)))
        )),
        ExerciseContainer(ElementId("diagonal-tower"), key("diagonalTowerTitle"), List(
          prompt("diagonal-tower-instructions", "diagonalTowerInstruction"), diagonalTowerExercise, spacingMatching)),
        ExerciseContainer(ElementId("tower-outline"), key("outlineTitle"), List(
          prompt("tower-outline-instructions", "outlineInstruction"), outlineExercise, rotationMatching)),
        ExerciseContainer(ElementId("star-square"), key("starSquareTitle"), List(
          prompt("star-square-instructions", "starSquareTask"), starSquareExercise)),
        ExerciseContainer(ElementId("square-flower"), key("squareFlowerTitle"), List(
          prompt("square-flower-instructions", "squareFlowerInstruction"), squareFlowerExercise)),
        flowerDeepening
      )
    )
  }

  private val key = LanguageMapContentId.inGroup("embroideryWorkbook")

  private def prompt(id: String, name: String): WorkbookElement = ContentDisplay.text(ElementId(id), key(name))

  private def answer(id: String): WorkbookElement = TextInteraction(ElementId("embroidery-" + id))

  /** Predicts what `program` draws by picking among the drawings of `programs`. */
  private def predictDrawing(id: String, program: String, programs: Seq[String]): WorkbookElement =
    PredictRunInteraction.withDrawingChoice(ElementId(s"embroidery-$id-run"), EmbroideryExplorations.program(program), ElementId(s"embroidery-$id-choice"), programs.map(EmbroideryExplorations.program))

  /** Predicts in words what `program`, typed in Python, draws, then runs it. */
  private def predictRun(id: String, program: String): WorkbookElement =
    PredictRunInteraction.withTextPrediction(ElementId(s"embroidery-$id-run"), EmbroideryExplorations.program(program), ElementId(s"embroidery-$id-prediction"))

  /** A program, typed in Python, to change freely. Its line shows no drawing, which would give away what a run of
    * `program` above it covers ([[predictRun]]); the editor shows it beside what `program` draws unchanged, named `original`.
    */
  private def changed(id: ElementId, program: String, original: LanguageMapContentId): ProgrammingExercise =
    ProgrammingExercise(id, EmbroideryExplorations.program(program), ProgrammingEditorConfig.embroidery, previews = ExercisePreviews.Listed(Nil,
      Seq(DerivedContent(WorkbookContent(original),
        ContentView.Drawing(DrawingSource.DrawnBy(ProgramSource.Fixed(EmbroideryExplorations.program(program))))))))

  /** A task to recreate `target`, typed in Python from `initialCode`, compared by its strokes. */
  private def recreate(id: ElementId, target: TurtleGraphic, initialCode: String = ""): ProgrammingExercise =
    ProgrammingExercise.recreateTurtleShape(id, ProgrammingState.fromRaw(initialCode, Python), ShapeTarget.Drawing(target),
      editorConfig = ProgrammingEditorConfig.embroidery)

  /** A recreation task whose target is the drawing of `solution`, which hints also compare the answer with; both
    * programs are typed Python. The palette marks
    * `newCommands` and `newStructures` as new to the task.
    */

  /** A task to recreate what `solution` draws; each of `calls` adds a shape test of what the call draws, against the
    * solution's drawing of the same call, described by its text.
    */
  private def recreateFromSolution(id: String, task: String, start: String, solution: String,
      structures: Set[ProgramStructure], commands: Set[String], newCommands: Set[String] = Set.empty,
      newStructures: Set[ProgramStructure] = Set.empty, calls: Seq[(ProgramEntry.Call, String)] = Nil): ProgrammingExercise = {
    val rules = ProgrammingEditorConfig(
      allowedDependencies = Seq(KnownDependencies.turtle, KnownDependencies.system),
      allowedStructures = structures,
      allowedCommands = Some(commands.map(BeReference.turtle) ++ ProgrammingEditorConfig.consoleOutput),
      newCommands = newCommands.map(BeReference.turtle),
      newStructures = newStructures)
    val target = ShapeTarget.SampleSolution(EmbroideryExplorations.program(solution))
    val callShapes = calls.zipWithIndex.map { case ((call, description), index) => RecreateShapeGrader(target,
      GradingImportance.REQUIRED_TEST, s"$id-call-${index + 1}", entry = call, publicDescription = Some(key(description)))
    }
    ProgrammingExercise.recreateTurtleShape(ElementId(id), EmbroideryExplorations.program(start).toSnapStructured, target, editorConfig = rules,
      graders = ProgrammingGraders(callShapes), instructionText = Some(key(task)))
  }

  /** A box `id` with an introduction (`<id>-intro`), a task (`<id>-task`) and the `exercise`. */
  private def taskContainer(id: String, title: String, introduction: String, task: String, exercise: ProgrammingExercise) =
    ExerciseContainer(ElementId(id), key(title), List(
      prompt(id + "-intro", introduction),
      prompt(id + "-task", task),
      exercise))

  private val moves = Set("forward", "left", "right", "penup", "pendown")
  private val functionStructures = Set(ProgramStructure.Repeat, ProgramStructure.Functions, ProgramStructure.Operators)
  private val variableStructures = functionStructures ++ Set(ProgramStructure.ForLoop, ProgramStructure.Variables)

  private val squareOf80 = "def square() -> None:\n    for _ in range(4):\n        turtle.forward(80)\n        turtle.left(90)\n"
  private val squareWithLength =
    "def square(length: int) -> None:\n    for _ in range(4):\n        turtle.forward(length)\n        turtle.left(90)\n"
  private val octagon =
    "def octagon(length: int) -> None:\n    for _ in range(8):\n        turtle.forward(length)\n        turtle.left(45)\n"

  private def polygon(lengthType: String) =
    s"def polygon(corners: int, length: $lengthType) -> None:\n    for _ in range(corners):\n        turtle.forward(length)\n" +
      "        turtle.left(360 / corners)\n"

  /** Moves without stitching, as lines of a function body nested `depth` levels deep. */
  private def skip(distance: Int, depth: Int = 2): String =
    Seq("turtle.penup()", s"turtle.forward($distance)", "turtle.pendown()").map("    " * depth + _ + "\n").mkString

  private def program(functions: String*)(main: String): String =
    functions.mkString("\n\n") + "\n\ndef main() -> None:\n" + main + "\n\nmain()\n"

  private lazy val secondSection: WorkbookSection = {
    val squareRosette = "    for _ in range(12):\n        square()\n        turtle.left(30)\n"
    // Nested squares at the bottom tip and two more up to each side, like a heart.
    val heart = "    turtle.left(45)\n    for _ in range(3):\n        fourSquares()\n" + skip(100) + "    turtle.penup()\n    turtle.goto(0, 0)\n" +
      "    for _ in range(2):\n        turtle.left(90)\n        turtle.forward(100)\n        turtle.right(90)\n        turtle.pendown()\n" +
      "        fourSquares()\n        turtle.penup()\n"

    def fourSquares(lengths: Int*) =
      "def fourSquares() -> None:\n" + lengths.map(length => s"    square($length)\n").mkString

    val squaresAndDots = "    for _ in range(6):\n        square(40)\n" + skip(60) + "        octagon(10)\n" + skip(60) +
      "        turtle.left(60)\n"
    // The triangle to the hexagon on one shared base side, each inside the next.
    val fourPolygons = (3 to 6).map(corners => s"    polygon($corners, 50)\n").mkString
    WorkbookSection.titled(ElementId("Section2"),
      key("sec2Title"),
      List(
        taskContainer("square-function", "squareFunctionTitle", "functionsIntro", "squareFunctionTask", recreateFromSolution(
          "embroidery-square-function", "squareFunctionTask",
          program("def square() -> None:\n    turtle.forward(80)\n    turtle.left(90)\n    turtle.forward(80)\n")(squareRosette),
          program(squareOf80)(squareRosette), functionStructures, moves)),
        taskContainer("square-heart", "squareParameterTitle", "parametersIntro", "squareParameterTask", recreateFromSolution(
          "embroidery-square-heart", "squareParameterTask",
          program("def square(length: int) -> None:\n    for _ in range(4):\n        turtle.forward(50)\n        turtle.left(90)\n",
            fourSquares(25, 100))(heart),
          program(squareWithLength, fourSquares(25, 50, 75, 100))(heart), functionStructures, moves + "goto", newCommands = Set("goto"))),
        ExerciseContainer(ElementId("find-drawing-statement"), key("findLineTitle"), List(
          prompt("find-line-roof-instructions", "findLineInstruction"),
          FindLineProgrammingExercise(ElementId("find-line-roof"), EmbroideryExplorations.program(
            """def square(side: float):
              |    for i in range(4):
              |        turtle.forward(side)
              |        turtle.left(90)
              |
              |def cross(side: float):
              |    turtle.goto(side, side)
              |    turtle.penup()
              |    turtle.goto(0, side)
              |    turtle.pendown()
              |    turtle.goto(side, 0)
              |
              |def roof(side: float):
              |    turtle.left(45)
              |    turtle.forward(side * 0.7)
              |    turtle.right(90)
              |    turtle.forward(side * 0.7)
              |
              |square(100)
              |cross(100)
              |turtle.penup()
              |turtle.goto(0, 100)
              |turtle.pendown()
              |roof(100)
              |""".stripMargin), lineIndex = 6))),
        taskContainer("squares-and-dots", "squaresAndDotsTitle", "callsIntro", "squaresAndDotsTask", recreateFromSolution(
          "embroidery-squares-and-dots", "squaresAndDotsTask",
          program(squareWithLength, octagon)("    square(40)\n"),
          program(squareWithLength, octagon)(squaresAndDots), functionStructures, moves)),
        taskContainer("polygons", "polygonsTitle", "yourTurnIntro", "polygonsTask", recreateFromSolution(
          "embroidery-polygons", "polygonsTask",
          program("def polygon(corners: int, length: int) -> None:\n    pass\n")(
            Seq(3, 4).map(corners => s"    polygon($corners, 50)\n").mkString),
          program(polygon("int"))(fourPolygons), functionStructures, moves,
          calls = Seq(ProgramEntry.call("polygon", ProgramValue.Integer(7), ProgramValue.Integer(40)) -> "polygonsCallCheck")))
      )
    )
  }

  private lazy val thirdSection: WorkbookSection = {
    def countedPolygons(until: Int, corners: String) =
      s"    for i in range(1, $until):\n        polygon($corners, 50)\n"

    def magicPolygons(start: Int, count: Int, step: String) =
      s"    magic: int = $start\n    for _ in range($count):\n        polygon(magic, 300 / magic)\n" +
        s"        magic = $step\n" + skip(130)

    WorkbookSection.titled(ElementId("Section3"),
      key("sec3Title"),
      List(
        taskContainer("counted-polygons", "countedPolygonsTitle", "patternsIntro", "countedPolygonsTask", recreateFromSolution(
          "embroidery-counted-polygons", "countedPolygonsTask",
          program(polygon("int"))(countedPolygons(4, "i + 1")), program(polygon("int"))(countedPolygons(9, "i + 2")), variableStructures, moves,
          newStructures = Set(ProgramStructure.ForLoop, ProgramStructure.Variables))),
        ExerciseContainer(ElementId("counting-with-variables"), key("magicTitle"), List(
          prompt("magic-polygons-instructions", "magicTask"),
          recreateFromSolution("embroidery-magic-polygons", "magicTask",
            program(polygon("float"))(magicPolygons(4, 4, "magic + 2")),
            program(polygon("float"))(magicPolygons(3, 5, "magic + magic")),
            variableStructures, moves))),
        ExerciseContainer(ElementId("hexagon-spiral"), key("hexagonSpiralTitle"), List(
          prompt("hexagon-spiral-instructions", "hexagonSpiralInstruction"),
          // A quarter along the side, 14 degrees and 90 % keep each hexagon's corners within about 0.5 % of a side
          // from the previous hexagon's sides (exactly: 13.9 degrees, 90.1 %).
          recreateFromSolution("embroidery-hexagon-spiral", "hexagonSpiralInstruction",
            program(polygon("float"))("    polygon(6, 200)\n"),
            program(polygon("float"))("    side: float = 200\n    for _ in range(20):\n        polygon(6, side)\n" +
              "        turtle.forward(side / 4)\n        turtle.left(14)\n        side = side * 0.9\n"),
            variableStructures, moves)))
      )
    )
  }

  private lazy val fourthSection: WorkbookSection =
    WorkbookSection.titled(ElementId("Section4"),
      key("sec4Title"),
      List(
        ExerciseContainer(ElementId("analyze-counting-repetitions"), key("sec4Ex1Title"), List(

          prompt("counting-repetitions-intro", "sec4Ex1Instr1"),

          prompt("explore-counting-instructions", "exploreFindLineTask"),
          EmbroideryExplorations.explore("embroidery-explore-counting", EmbroideryExplorations.countedSquares(fixed = false), 9),

          prompt("counting-blocks-question", "sec4Ex1Instr2"),
          TextInteraction(ElementId("text-counting-blocks")),

          prompt("counting-error-question", "sec4Ex1Instr3"),
          TextInteraction(ElementId("text-counting-error")),

          prompt("counting-fix-instructions", "sec4Ex1Instr4"),
          EmbroideryExplorations.change("embroidery-change-counting-fix", EmbroideryExplorations.countedSquares(fixed = false),
            EmbroideryExplorations.countedSquares(fixed = true), key("sec4Ex1Instr4")),

          prompt("counting-benefit-question", "sec4Ex1Instr6"),
          TextInteraction(ElementId("text-counting-benefit")),
        )),
        ExerciseContainer(ElementId("use-counting-repetitions"), key("sec4Ex2Title"), List(
          prompt("houses-larger-instructions", "recreateShapeWithCountingTask"),
          countingPattern("embroidery-houses-larger", "houses_larger"),

          prompt("circles-larger-instructions", "recreateShapeWithCountingTask"),
          countingPattern("embroidery-circles-larger", "circles_larger"),
        ))
      )
    )

  private lazy val introSection: WorkbookSection =
    WorkbookSection.titled(ElementId("SectionIntro"),
      key("sec0Title"),
      List(
        ExerciseContainer(ElementId("workshop-aim"), key("sec0Ex1Title"), List(
          prompt("workshop-goal", "sec0Ex1Instr1"),
          prompt("workshop-motivation-image", "motivationImage"),
          prompt("workshop-part-programming", "sec0Ex1Instr2"),
          prompt("workshop-part-embroidery", "sec0Ex1Instr3"),
        ))
      ))

  private lazy val fifthSection: WorkbookSection = WorkbookSection.titled(ElementId("Section5"), key("sec5Title"), List(
    ExerciseContainer(ElementId("division-remainder"), key("sec5Ex1Title"), List(prompt("division-remainder-intro", "sec5ModuloIntro")) ++
      (1 to 7).toList.map(i => NumberInteraction(ElementId("embroidery-modulo-" + i), NumberMode.Integer, label = Some(key("sec5Modulo" + i))))),
    ExerciseContainer(ElementId("explore-conditionals"), key("sec5Ex2Title"), List(
      prompt("condition-prediction-question", "sec5Predict"), predictRun("condition", EmbroideryTargets.conditionExample),
      prompt("condition-explanation-question", "sec5Explain"), answer("condition-explanation"),
      prompt("condition-example-instructions", "sec5Example"),
      changed(ElementId("embroidery-condition-example"), EmbroideryTargets.conditionExample, key("sec5Original")))),
    ExerciseContainer(ElementId("nested-conditionals"), key("sec5NestedTitle"), List(
      prompt("nested-condition-prediction-question", "sec5NestedPredict"), predictDrawing("nested-condition", EmbroideryTargets.nestedExample,
        Seq(EmbroideryTargets.nestedExample.replace("% 3", "% 2"), EmbroideryTargets.nestedExample, EmbroideryTargets.nestedExample.replace("% 3", "% 1"))),
      prompt("nested-condition-explanation-question", "sec5NestedExplain"), answer("nested-condition-explanation"))),
    ExerciseContainer(ElementId("conditions-in-patterns"), key("sec5Ex3Title"), List(
      prompt("alternate-instructions", "sec5Alternate"), recreate(ElementId("embroidery-alternate"), EmbroideryTargets.housePattern(2)),
      prompt("every-fourth-instructions", "sec5EveryFourth"), recreate(ElementId("embroidery-every-fourth"), EmbroideryTargets.housePattern(4)),
      prompt("condition-reflection-question", "sec5Reflect"), answer("condition-reflection")))
  ))

  private lazy val sixthSection: WorkbookSection = WorkbookSection.titled(ElementId("Section6"), key("sec6Title"), List(
    ExerciseContainer(ElementId("block-calls-itself"), key("sec6Ex1Title"), List(
      prompt("recursion-intro", "sec6Introduction"), prompt("spiral-prediction-question", "sec6Predict"),
      predictDrawing("spiral", EmbroideryTargets.spiralExample,
        Seq(EmbroideryTargets.squareExample, EmbroideryTargets.spiralExample, EmbroideryTargets.spiralExample.replace("right(90)", "right(120)"))),
      prompt("spiral-compare-instructions", "sec6Compare"), answer("spiral-explanation"))),
    CreateSharedSections.kochCurve,
    CreateSharedSections.kochSnowflake(),
    ExerciseContainer(ElementId("branching-star"), key("sec6Ex5Title"), List(
      prompt("branches-instructions", "sec6Branches"), recreate(ElementId("embroidery-branches"), EmbroideryTargets.branches),
      prompt("recursion-termination-question", "sec6Termination"), answer("recursion-termination")))
  ))

  /** Stitching needs TurtleStitch: its programs keep their stitch blocks and are downloaded and run there. */
  private lazy val stitchSection: WorkbookSection =
    WorkbookSection.titled(ElementId("SectionStitches"),
      key("stitchSectionTitle"),
      List(
        ExerciseContainer(ElementId("first-stitch-program"), key("stitchFirstTitle"), List(
          prompt("stitches-intro", "stitchIntro"),
          createExploreExerciseDownloadInteraction(ElementId("program-explore-simple-forward"), "simple_forward"),
          prompt("first-stitch-program-instructions", "sec1Ex1Instr3"),
          LabeledCheckboxInteraction(ElementId("check-first-stitch-program-run"), key("confirmTaskDone")),
          prompt("stitch-count-question", "sec1Ex1Instr4"),
          TextInteraction(ElementId("text-stitch-count")),
          prompt("run-again-question", "sec1Ex1Instr5"),
          TextInteraction(ElementId("text-run-again")),
        )),
        ExerciseContainer(ElementId("second-stitch-program"), key("sec1Ex2Title"), List(
          prompt("second-stitch-program-instructions", "sec1Ex2Instr1"),
          createExploreExerciseDownloadInteraction(ElementId("program-explore-reset-forward"), "reset_forward"),
          prompt("second-program-difference-question", "sec1Ex2Instr2"),
          TextInteraction(ElementId("text-second-program-difference")),
          prompt("run-stitch-length-question", "sec1Ex2Instr3"),
          TextInteraction(ElementId("text-run-stitch-length")),
          prompt("cross-stitch-question", "sec1Ex2Instr4"),
          TextInteraction(ElementId("text-cross-stitch")),
        )),
        ExerciseContainer(ElementId("stitches-in-program"), key("stitchTatamiTitle"), List(
          prompt("stitch-program-instructions", "analyzeProgramTask"),
          createExploreExerciseDownloadInteraction(ElementId("program-explore-stitch-parameters"), "parameter_error"),
          prompt("green-part-question", "sec4Ex1Instr5"),
          TextInteraction(ElementId("text-green-part")),
        ))
      ))

  private lazy val finalSection: WorkbookSection =
    WorkbookSection.titled(ElementId("Section7"),
      key("sec7Title"),
      List(
        ExerciseContainer(ElementId("masterpiece"), key("sec7Ex1Title"),
          List(
            prompt("masterpiece-intro", "sec7Ex1Instr1"),
            prompt("masterpiece-requirements-intro", "sec7Ex1Instr2"),
            prompt("masterpiece-requirements", "sec7Ex1Instr3"),
            prompt("masterpiece-saved", "sec7Ex1Instr4"),
            ProgrammingExercise.free(ElementId("program-masterpiece"), editorConfig = ProgrammingEditorConfig.embroidery),
            prompt("masterpiece-reflection-question", "sec7DesignReflection"), answer("masterpiece-reflection"),
            LabeledCheckboxInteraction(ElementId("embroidery-ready-to-stitch"), key("sec7Ready")),
          ))
      ))

}
