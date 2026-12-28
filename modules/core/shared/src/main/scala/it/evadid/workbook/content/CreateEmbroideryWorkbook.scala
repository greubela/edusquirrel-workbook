package it.evadid.workbook.content

import it.evadid.workbook.elements.{ContentView, DrawingSource, ProgramSource}

import it.evadid.workbook.interactions.programming.{ProgramStructure, ProgrammingEditorConfig, ProgrammingExercise, ProgrammingGraders}
import it.evadid.vm.code.defining.BeCallableReference
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.interactions.programming.findLine.FindLineProgrammingExercise
import it.evadid.workbook.interactions.assignment.AssignmentInteraction
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{ProgramStructureGrader, ProgramStructureRequirement, RecreateShapeGrader, ShapeTarget}
import it.evadid.workbook.abstractions.grading.GradingImportance
import it.evadid.vm.execution.{ProgramEntry, ProgramValue}
import it.evadid.vm.execution.turtle.TurtleGraphic

import it.evadid.core.datastructures.language.LanguageConfig

import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.session.user.User
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement}
import it.evadid.workbook.elements.structure.{ExerciseSelection, Workbook, WorkbookSection}
import it.evadid.workbook.content.wip.EmbroideryPreviewTargets

case class CreateEmbroideryWorkbook() extends WorkbookFactory {

  override val languages: LanguageConfig = LanguageConfig(
    availableHumanLanguages = Seq(German, English, Spanish, French, Ukrainian, Danish, Turkish),
    availableProgrammingLanguages = Seq(SnapLanguage, Python, Java),
    defaultProgrammingLanguage = Some(SnapLanguage))

  override val workbookId: ElementId = ElementId("EmbroideryWorkbook") // todo: Lang map should automatically prefix this

  override lazy val createWorkbook: Workbook = {
    workbook(
      "embroideryWorkbook/workbookTitle",
      List(
        introSection,
        firstSection,
        secondSection,
        thirdSection,
        fourthSection,
        fifthSection,
        stitchSection,
        finalSection
      ),
      User.AndreGreubel
    )
  }

  private def createExploreExerciseDownloadInteraction(filename: String): WorkbookElement = {
    val fileRelToResources = "workbookresources/embroidery/existingProjects/" + filename + ".xml"
    ProgrammingExercise.exploreProject(nextId("exploreProject"), fileRelToResources)
  }

  /** The pattern `shape` ([[EmbroideryPreviewTargets.shape]]) to program with own blocks and counting loops. */
  private def countingPattern(id: String, shape: String): ProgrammingExercise =
    ProgrammingExercise.recreateTurtleShape(ElementId(id), pythonTurtle("").toSnapStructured, ShapeTarget.Drawing(EmbroideryPreviewTargets.shape(shape)),
      editorConfig = EmbroideryExplorations.editorConfig, graders = ProgrammingGraders(Seq(ProgramStructureGrader(
        ProgramStructureRequirement.UsesLoop, id + "-loop", key("repeatRequired")))),
      instructionText = Some(key("recreateShapeWithCountingTask")))

  private def squareExercise(id: String, instruction: String, withRepeat: Boolean): ProgrammingExercise = {
    val rules = ProgrammingEditorConfig(
      allowedDependencies = Seq(KnownDependencies.turtle, KnownDependencies.system),
      allowedStructures = if withRepeat then Set(ProgramStructure.Repeat) else Set.empty,
      allowedCommands = Some(Set("forward", "turnLeft").map(BeCallableReference.turtle) ++ ProgrammingEditorConfig.consoleOutput),
      newStructures = if withRepeat then Set(ProgramStructure.Repeat) else Set.empty)
    val start = ProgrammingState.fromRaw(
      "public class Main { public static void main(String[] args) { Turtle.forward(100); Turtle.turnLeft(90); Turtle.forward(100); } }",
      Java, Set(KnownDependencies.turtle)).toSnapStructured
    val target = ShapeTarget.Drawing(TurtleGraphic(Seq.fill(4)(Seq(TurtleCommand.Forward(100.0), TurtleCommand.Left(90.0))).flatten))
    val instructionId = LanguageMapContentId("embroideryWorkbook/" + instruction)
    val checks = Option.when(withRepeat)(ProgramStructureGrader(
      ProgramStructureRequirement.UsesLoop, id + "-repeat", LanguageMapContentId("embroideryWorkbook/repeatRequired"))).toSeq
    ProgrammingExercise.recreateTurtleShape(ElementId(id), start, target, editorConfig = rules,
      graders = ProgrammingGraders(checks), instructionText = Some(instructionId))
  }

  /** A matching of Python `programs`, numbered 1, 2, 3 in display order, to the drawings of `drawings`, lettered A, B,
    * C; `expected` gives each program's drawing.
    */
  private def matching(id: String, programs: Seq[String], drawings: Seq[String], expected: Seq[Int]): AssignmentInteraction = {
    def state(code: String) = ProgrammingState.fromRaw(code, Python, Set(KnownDependencies.turtle))

    val shownPrograms = programs.zipWithIndex.map { (code, position) =>
      WorkbookContent.DerivedContent(WorkbookContent(key(s"matchingProgram${position + 1}")),
        ContentView.Program(ProgramSource.Fixed(state(code))))
    }
    val shownDrawings = drawings.zip(Seq("A", "B", "C")).map { (code, letter) =>
      WorkbookContent.DerivedContent(WorkbookContent(key("matchingDrawing" + letter)), ContentView.Drawing(
        DrawingSource.DrawnBy(ProgramSource.Fixed(state(code)))))
    }
    AssignmentInteraction.matching(ElementId(id), Some(key("matchingInstruction")), shownPrograms, shownDrawings, Some(expected))
  }

  private def manualPolygon(corners: Int): String = s"forward(80)\nleft(${360 / corners})\n" * corners

  /** Two programs draw the pentagon, the one without a loop beside the one with it; the square tells them apart. */
  private def polygonMatching: AssignmentInteraction =
    matching("embroidery-polygon-loops",
      Seq(manualPolygon(5), "for _ in range(5):\n    forward(80)\n    left(72)\n", manualPolygon(4)),
      Seq(manualPolygon(4), manualPolygon(5)), Seq(1, 1, 0))

  private val towerSquare = "for _ in range(4):\n    forward(25)\n    left(90)\n"

  /** `count` squares of side 25, each followed by `step`. */
  private def tower(count: Int, step: String): String =
    s"for _ in range($count):\n" + (towerSquare + step).linesIterator.map("    " + _).mkString("\n") + "\n"

  private def moveUp(distance: Double) = s"left(90)\npenup()\nforward($distance)\npendown()\nright(90)\n"

  /** Two squares stacked by a loop or without one, twice as far apart, and a half-overlapping distractor. */
  private def spacingMatching: AssignmentInteraction =
    matching("embroidery-tower-spacing",
      Seq(tower(2, moveUp(25)), (towerSquare + moveUp(25)) * 2, tower(2, moveUp(50))),
      Seq(tower(2, moveUp(25)), tower(2, moveUp(50)), tower(2, moveUp(12.5))), Seq(0, 0, 1))

  /** Five squares turned by 9 degrees each: as a curved tower, as a fan around one corner and as a straight tower. */
  private def rotationMatching: AssignmentInteraction = {
    val curved = tower(5, moveUp(25) + "left(9)\n")
    val fan = tower(5, "left(9)\n")
    val parallel = tower(5, "left(99)\npenup()\nforward(25)\npendown()\nright(9)\nright(90)\n")
    matching("embroidery-tower-rotation", Seq(curved, fan, parallel), Seq(fan, parallel, curved), Seq(2, 0, 1))
  }

  /** An M of four 100-step lines, standing on its left foot; its second line is the first that goes down. */
  private def mFindLineExercise: FindLineProgrammingExercise =
    FindLineProgrammingExercise(ElementId("embroidery-find-line-m"), pythonTurtle(
      "left(90)\nforward(100)\nright(150)\nforward(100)\nleft(120)\nforward(100)\nright(150)\nforward(100)\n"), lineIndex = 1)

  private def diagonalTowerRules(newCommands: Set[String]) = ProgrammingEditorConfig(
    allowedDependencies = Seq(KnownDependencies.turtle, KnownDependencies.system),
    allowedStructures = Set(ProgramStructure.Repeat),
    allowedCommands = Some(moves.map(BeCallableReference.turtle) ++ ProgrammingEditorConfig.consoleOutput),
    newCommands = newCommands.map(BeCallableReference.turtle))

  private def diagonalTowerExercise: ProgrammingExercise = {
    // Moving to the next square needs only the pen and moves, so the palette offers no operators.
    val start = ProgrammingState.fromRaw(
      "for _ in range(5):\n    for _ in range(4):\n        forward(50)\n        left(90)\n",
      Python, Set(KnownDependencies.turtle)).toSnapStructured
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
    val stairs = "    for _ in range(5):\n        forward(25)\n        left(90)\n        forward(25)\n        right(90)\n"
    val solution = "for _ in range(2):\n    forward(25)\n" + stairs + "    left(90)\n    forward(25)\n    left(90)\n"
    ProgrammingExercise.recreateTurtleShape(ElementId("embroidery-tower-outline"),
      pythonTurtle("forward(50)\nleft(90)\nforward(25)\n").toSnapStructured, ShapeTarget.SampleSolution(pythonTurtle(solution)),
      editorConfig = diagonalTowerRules(Set.empty),
      instructionText = Some(key("outlineInstruction")))
  }

  private def squareFlowerExercise: ProgrammingExercise = {
    val rules = ProgrammingEditorConfig(
      allowedDependencies = Seq(KnownDependencies.turtle, KnownDependencies.system),
      // Negative headings such as setheading(-45) are numbers, not operators.
      allowedStructures = Set(ProgramStructure.Repeat),
      allowedCommands = Some(Set("forward", "left", "right", "setheading", "goto", "clear")
        .map(BeCallableReference.turtle) ++ ProgrammingEditorConfig.consoleOutput),
      newCommands = Set("setheading", "goto", "clear").map(BeCallableReference.turtle))
    val start = ProgrammingState.fromRaw(
      "left(45)\nfor _ in range(4):\n    forward(100)\n    left(90)\n",
      Python, Set(KnownDependencies.turtle)).toSnapStructured
    val square = Seq.fill(4)(Seq(TurtleCommand.Forward(100.0), TurtleCommand.Right(90.0))).flatten
    // Snap's directions 135 and 180 mean -45 and -90 in the shared mathematical heading convention.
    val petals = Seq.fill(6)(square :+ TurtleCommand.Right(60.0)).flatten
    val target = ShapeTarget.Drawing(TurtleGraphic(Seq(TurtleCommand.SetHeading(-45.0)) ++ petals ++
      Seq(TurtleCommand.SetHeading(-90.0), TurtleCommand.Forward(250.0))))
    ProgrammingExercise.recreateTurtleShape(ElementId("embroidery-square-flower"), start, target,
      editorConfig = rules, instructionText = Some(LanguageMapContentId("embroideryWorkbook/squareFlowerInstruction")))
  }

  /** Ten shapes after the flower as an optional deepening: each needs only what the section taught (moves, the pen,
    * `goto` and nested repetitions with whole-degree turns). Most come from the 365 daily turtle shapes.
    */
  private def flowerDeepening: ExerciseSelection = {
    def block(lines: String*): String = lines.map(_ + "\n").mkString

    def indent(code: String): String = code.linesIterator.map("    " + _ + "\n").mkString

    def repeat(times: Int, body: String): String = s"for _ in range($times):\n" + indent(body)

    def polygon(corners: Int, side: Int): String = repeat(corners, block(s"forward($side)", s"left(${360 / corners})"))

    def star(points: Int, angle: Int): String = repeat(points, block("forward(200)", s"right($angle)"))

    val tooth = block("left(90)", "forward(20)", "right(90)", "forward(20)", "right(90)", "forward(20)", "left(90)", "forward(20)")
    val twig = block("left(45)", "forward(30)", "forward(-30)", "right(90)", "forward(30)", "forward(-30)", "left(45)")
    val crystal = repeat(6, repeat(3, "forward(40)\n" + twig) + block("forward(30)", "forward(-150)", "left(60)"))
    // A Greek key between two border lines: each key is a 50-step base and a hook; the pen is up whenever it goes back.
    val borders = block("penup()", "goto(0, -10)", "pendown()", "goto(350, -10)", "penup()", "goto(0, 60)", "pendown()",
      "goto(350, 60)", "penup()", "goto(0, 0)", "pendown()")
    val greekKey = block("forward(50)", "penup()", "forward(-40)", "pendown()", "left(90)", "forward(40)", "right(90)",
      "forward(30)", "right(90)", "forward(20)", "right(90)", "forward(10)", "right(90)", "forward(10)", "penup()",
      "right(90)", "forward(20)", "right(90)", "forward(30)", "left(90)", "pendown()")

    def shape(name: String, start: String, solution: String) = ExerciseSelection.Choice(key(name + "Title"),
      recreateFromSolution("embroidery-deepening-" + name, name + "Task", start, solution, Set(ProgramStructure.Repeat),
        moves ++ Set("goto", "setheading")))

    ExerciseSelection(ElementId("embroidery-flower-deepening"), key("flowerDeepeningTitle"), 0, List(
      shape("pentagram", "forward(200)\n", star(5, 144)),
      shape("octagram", "forward(200)\n", star(8, 135)),
      shape("triangleRosette", polygon(3, 150), repeat(9, polygon(3, 150) + "left(40)\n")),
      shape("hexagonRosette", polygon(6, 60), repeat(12, polygon(6, 60) + "left(30)\n")),
      shape("pentagonRosette", polygon(5, 70), repeat(10, polygon(5, 70) + "left(36)\n")),
      shape("octagonRosette", polygon(8, 45), repeat(8, polygon(8, 45) + "left(45)\n")),
      shape("gear", tooth, repeat(10, tooth + "left(36)\n")),
      shape("meander", borders, borders + repeat(7, greekKey)),
      shape("starWreath", star(5, 144).replace("200", "70"),
        repeat(10, star(5, 144).replace("200", "70") + block("penup()", "forward(70)", "pendown()", "right(36)"))),
      shape("iceCrystal", "forward(40)\n", crystal)))
  }

  private lazy val firstSection: WorkbookSection = {
    section(
      ElementId("Section1"),
      "embroideryWorkbook/sec1Title",
      List(
        container("embroideryWorkbook/firstShapesTitle", List(
          contentDisplay("embroideryWorkbook/introSquareInstruction"),
          squareExercise("embroidery-square-commands", "introSquareInstruction", withRepeat = false),
          contentDisplay("embroideryWorkbook/mFindLineInstruction"),
          mFindLineExercise
        )),
        container("embroideryWorkbook/introSquareTitle", List(
          contentDisplay("embroideryWorkbook/introRepeatInstruction"),
          squareExercise("embroidery-square-repeat", "introRepeatInstruction", withRepeat = true),
          polygonMatching,
          contentChoice(ElementId("embroidery-repeat-benefits"), key("repeatBenefitsQuestion"),
            Seq("repeatBenefitTyping", "repeatBenefitChanges", "repeatBenefitReadable", "repeatBenefitSpeed",
              "repeatBenefitCount").map(key), allowMultiple = true, expected = Some(Seq(0, 1, 2, 4)))
        )),
        container("embroideryWorkbook/diagonalTowerTitle", List(
          contentDisplay("embroideryWorkbook/diagonalTowerInstruction"), diagonalTowerExercise, spacingMatching)),
        container("embroideryWorkbook/outlineTitle", List(
          contentDisplay("embroideryWorkbook/outlineInstruction"), outlineExercise, rotationMatching)),
        container("embroideryWorkbook/squareFlowerTitle", List(
          contentDisplay("embroideryWorkbook/squareFlowerInstruction"), squareFlowerExercise)),
        flowerDeepening
      )
    )
  }

  private def key(name: String) = LanguageMapContentId("embroideryWorkbook/" + name)

  private def pythonTurtle(code: String): ProgrammingState =
    ProgrammingState.fromRaw(code, Python, Set(KnownDependencies.turtle))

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
      allowedCommands = Some(commands.map(BeCallableReference.turtle) ++ ProgrammingEditorConfig.consoleOutput),
      newCommands = newCommands.map(BeCallableReference.turtle),
      newStructures = newStructures)
    val target = ShapeTarget.SampleSolution(pythonTurtle(solution))
    val callShapes = calls.zipWithIndex.map { case ((call, description), index) => RecreateShapeGrader(target,
      GradingImportance.REQUIRED_TEST, s"$id-call-${index + 1}", entry = call, publicDescription = Some(key(description))) }
    ProgrammingExercise.recreateTurtleShape(ElementId(id), pythonTurtle(start).toSnapStructured, target, editorConfig = rules,
      graders = ProgrammingGraders(callShapes), instructionText = Some(key(task)))
  }

  private def taskContainer(title: String, introduction: String, task: String, exercise: ProgrammingExercise) =
    container("embroideryWorkbook/" + title, List(
      contentDisplay("embroideryWorkbook/" + introduction),
      contentDisplay("embroideryWorkbook/" + task),
      exercise))

  private val moves = Set("forward", "left", "right", "penup", "pendown")
  private val functionStructures = Set(ProgramStructure.Repeat, ProgramStructure.Functions, ProgramStructure.Operators)
  private val variableStructures = functionStructures ++ Set(ProgramStructure.ForLoop, ProgramStructure.Variables)

  private val squareOf80 = "def square() -> None:\n    for _ in range(4):\n        forward(80)\n        left(90)\n"
  private val squareWithLength =
    "def square(length: int) -> None:\n    for _ in range(4):\n        forward(length)\n        left(90)\n"
  private val octagon =
    "def octagon(length: int) -> None:\n    for _ in range(8):\n        forward(length)\n        left(45)\n"

  private def polygon(lengthType: String) =
    s"def polygon(corners: int, length: $lengthType) -> None:\n    for _ in range(corners):\n        forward(length)\n" +
      "        left(360 / corners)\n"

  /** Moves without stitching, as lines of a function body nested `depth` levels deep. */
  private def skip(distance: Int, depth: Int = 2): String =
    Seq("penup()", s"forward($distance)", "pendown()").map("    " * depth + _ + "\n").mkString

  private def program(functions: String*)(main: String): String =
    functions.mkString("\n\n") + "\n\ndef main() -> None:\n" + main + "\n\nmain()\n"

  private lazy val secondSection: WorkbookSection = {
    val squareRosette = "    for _ in range(12):\n        square()\n        left(30)\n"
    // Nested squares at the bottom tip and two more up to each side, like a heart.
    val heart = "    left(45)\n    for _ in range(3):\n        fourSquares()\n" + skip(100) + "    penup()\n    goto(0, 0)\n" +
      "    for _ in range(2):\n        left(90)\n        forward(100)\n        right(90)\n        pendown()\n" +
      "        fourSquares()\n        penup()\n"

    def fourSquares(lengths: Int*) =
      "def fourSquares() -> None:\n" + lengths.map(length => s"    square($length)\n").mkString

    val squaresAndDots = "    for _ in range(6):\n        square(40)\n" + skip(60) + "        octagon(10)\n" + skip(60) +
      "        left(60)\n"
    // The triangle to the hexagon on one shared base side, each inside the next.
    val fourPolygons = (3 to 6).map(corners => s"    polygon($corners, 50)\n").mkString
    section(
      ElementId("Section2"),
      "embroideryWorkbook/sec2Title",
      List(
        taskContainer("squareFunctionTitle", "functionsIntro", "squareFunctionTask", recreateFromSolution(
          "embroidery-square-function", "squareFunctionTask",
          program("def square() -> None:\n    forward(80)\n    left(90)\n    forward(80)\n")(squareRosette),
          program(squareOf80)(squareRosette), functionStructures, moves)),
        taskContainer("squareParameterTitle", "parametersIntro", "squareParameterTask", recreateFromSolution(
          "embroidery-square-heart", "squareParameterTask",
          program("def square(length: int) -> None:\n    for _ in range(4):\n        forward(50)\n        left(90)\n",
            fourSquares(25, 100))(heart),
          program(squareWithLength, fourSquares(25, 50, 75, 100))(heart), functionStructures, moves + "goto", newCommands = Set("goto"))),
        container("embroideryWorkbook/findLineTitle", List(
          contentDisplay("embroideryWorkbook/findLineInstruction"),
          FindLineProgrammingExercise(ElementId("find-line-roof"), pythonTurtle(
            """from turtle import *
              |
              |def square(side: float):
              |    for i in range(4):
              |        forward(side)
              |        left(90)
              |
              |def cross(side: float):
              |    goto(side, side)
              |    penup()
              |    goto(0, side)
              |    pendown()
              |    goto(side, 0)
              |
              |def roof(side: float):
              |    left(45)
              |    forward(side * 0.7)
              |    right(90)
              |    forward(side * 0.7)
              |
              |square(100)
              |cross(100)
              |penup()
              |goto(0, 100)
              |pendown()
              |roof(100)
              |""".stripMargin), lineIndex = 6))),
        taskContainer("squaresAndDotsTitle", "callsIntro", "squaresAndDotsTask", recreateFromSolution(
          "embroidery-squares-and-dots", "squaresAndDotsTask",
          program(squareWithLength, octagon)("    square(40)\n"),
          program(squareWithLength, octagon)(squaresAndDots), functionStructures, moves)),
        taskContainer("polygonsTitle", "yourTurnIntro", "polygonsTask", recreateFromSolution(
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

    section(
      ElementId("Section3"),
      "embroideryWorkbook/sec3Title",
      List(
        taskContainer("countedPolygonsTitle", "patternsIntro", "countedPolygonsTask", recreateFromSolution(
          "embroidery-counted-polygons", "countedPolygonsTask",
          program(polygon("int"))(countedPolygons(4, "i + 1")), program(polygon("int"))(countedPolygons(9, "i + 2")), variableStructures, moves,
          newStructures = Set(ProgramStructure.ForLoop, ProgramStructure.Variables))),
        container("embroideryWorkbook/magicTitle", List(
          contentDisplay("embroideryWorkbook/magicTask"),
          recreateFromSolution("embroidery-magic-polygons", "magicTask",
            program(polygon("float"))(magicPolygons(4, 4, "magic + 2")),
            program(polygon("float"))(magicPolygons(3, 5, "magic + magic")),
            variableStructures, moves))),
        container("embroideryWorkbook/hexagonSpiralTitle", List(
          contentDisplay("embroideryWorkbook/hexagonSpiralInstruction"),
          // A quarter along the side, 14 degrees and 90 % keep each hexagon's corners within about 0.5 % of a side
          // from the previous hexagon's sides (exactly: 13.9 degrees, 90.1 %).
          recreateFromSolution("embroidery-hexagon-spiral", "hexagonSpiralInstruction",
            program(polygon("float"))("    polygon(6, 200)\n"),
            program(polygon("float"))("    side: float = 200\n    for _ in range(20):\n        polygon(6, side)\n" +
              "        forward(side / 4)\n        left(14)\n        side = side * 0.9\n"),
            variableStructures, moves)))
      )
    )
  }

  private lazy val fourthSection: WorkbookSection =
    section(
      ElementId("Section4"),
      "embroideryWorkbook/sec4Title",
      List(
        container("embroideryWorkbook/sec4Ex1Title", List(

          contentDisplay("embroideryWorkbook/sec4Ex1Instr1"),

          contentDisplay("embroideryWorkbook/exploreFindLineTask"),
          EmbroideryExplorations.explore("embroidery-explore-counting", EmbroideryExplorations.countedSquares(fixed = false), 9),

          contentDisplay("embroideryWorkbook/sec4Ex1Instr2"),
          createTextInput(),

          contentDisplay("embroideryWorkbook/sec4Ex1Instr3"),
          createTextInput(),

          contentDisplay("embroideryWorkbook/sec4Ex1Instr4"),
          EmbroideryExplorations.change("embroidery-change-counting-fix", EmbroideryExplorations.countedSquares(fixed = false),
            EmbroideryExplorations.countedSquares(fixed = true), key("sec4Ex1Instr4")),

          contentDisplay("embroideryWorkbook/sec4Ex1Instr6"),
          createTextInput(),
        )),
        container("embroideryWorkbook/sec4Ex2Title", List(
          contentDisplay("embroideryWorkbook/recreateShapeWithCountingTask"),
          countingPattern("embroidery-houses-larger", "houses_larger"),

          contentDisplay("embroideryWorkbook/recreateShapeWithCountingTask"),
          countingPattern("embroidery-circles-larger", "circles_larger"),
        ))
      )
    )

  private lazy val introSection: WorkbookSection =
    section(
      ElementId("SectionIntro"),
      "embroideryWorkbook/sec0Title",
      List(
        container("embroideryWorkbook/sec0Ex1Title", List(
          contentDisplay("embroideryWorkbook/sec0Ex1Instr1"),
          contentDisplay("embroideryWorkbook/sec0Ex1Instr2"),
          contentDisplay("embroideryWorkbook/sec0Ex1Instr3"),
        ))
      ))

  private lazy val fifthSection: WorkbookSection =
    section(
      ElementId("Section5"),
      "embroideryWorkbook/sec5Title",
      List(
        container("embroideryWorkbook/sec5Ex1Title", List(
          contentDisplay("embroideryWorkbook/sec5Ex1Instr1"),
        ))
      ))

  /** Stitching needs TurtleStitch: the program keeps its stitch blocks and is downloaded and run there. */
  private lazy val stitchSection: WorkbookSection =
    section(
      ElementId("SectionStitches"),
      "embroideryWorkbook/stitchSectionTitle",
      List(
        container("embroideryWorkbook/stitchTatamiTitle", List(
          contentDisplay("embroideryWorkbook/stitchIntro"),
          contentDisplay("embroideryWorkbook/analyzeProgramTask"),
          createExploreExerciseDownloadInteraction("parameter_error"),
          contentDisplay("embroideryWorkbook/sec4Ex1Instr5"),
          createTextInput(),
        ))
      ))

  private lazy val finalSection: WorkbookSection =
    section(
      ElementId("Section7"),
      "embroideryWorkbook/sec7Title",
      List(
        container("embroideryWorkbook/sec7Ex1Title",
          List(
            contentDisplay("embroideryWorkbook/sec7Ex1Instr1"),
            contentDisplay("embroideryWorkbook/sec7Ex1Instr2"),
            contentDisplay("embroideryWorkbook/sec7Ex1Instr3"),
            contentDisplay("embroideryWorkbook/sec7Ex1Instr4"),
            // Projects come from TurtleStitch and go back to it, so they travel as Snap projects.
            ProgrammingExercise.freeDrawing(nextId("recreateShape"), ProgrammingEditorConfig.allLibraries.copy(allowedLanguages = Seq(SnapLanguage))),
          ))
      ))

}
