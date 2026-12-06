package it.evadid.homepage.workbook.content

import it.evadid.workbook.interactions.programming.{ProgramStructure, ProgrammingEditorConfig, ProgrammingExercise, ProgrammingGraders}
import it.evadid.vm.code.defining.BeCallableReference
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.workbook.interactions.matching.{MatchingContent, MatchingInteraction}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{ProgramStructureGrader, ProgramStructureRequirement, TurtleGraphic}

import it.evadid.core.datastructures.language.LanguageConfig

import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.user.User
import it.evadid.homepage.control.model.*
import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{TurtleStitchRecreateShapeInteractionLegacy}
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}

case class CreateEmbroideryWorkbook(override val fullInfo: FullInfo) extends WorkbookFactory {

  override val languages: LanguageConfig = LanguageConfig(
    availableHumanLanguages = Seq(German, English, Spanish, French, Ukrainian, Danish, Turkish),
    availableProgrammingLanguages = Seq(SnapLanguage, Python, Java),
    defaultProgrammingLanguage = Some(SnapLanguage))

  override val workbookId: String = "EmbroideryWorkbook" // todo: Lang map should automatically prefix this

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
        //sixthSection,
        finalSection
      ),
      User.AndreGreubel
    )
  }

  private def createExploreExerciseDownloadInteraction(filename: String): WorkbookElement = {
    val fileRelToResources = "workbookresources/embroidery/existingProjects/" + filename + ".xml"
    //TurtleStitchExploreProjectExercise.createElementLine(fullInfo, fileDesc)
    ProgrammingExercise.exploreProject(nextId("exploreProject"), fileRelToResources)
  }

  private def createRecreateShapeUploadInteraction(imageName: String): WorkbookElement = {
    //val fileDesc = fullInfo.contentControl.fileFactory.relativeToResourceFolder("workbookresources/embroidery/desiredShapes/" + imageName + ".png")
    val nameRelToResources = "workbookresources/embroidery/desiredShapes/" + imageName + ".png"
    //val imgElement = HtmlImageElement(fileDesc, fullInfo)
    //TurtleStitchRecreateShapeExercise.createInteractionElement(fullInfo, nextId("recreateShape"), imgElement)
    TurtleStitchRecreateShapeInteractionLegacy(nextId("recreateShape"), nameRelToResources)
  }

  private def squareExercise(id: String, instruction: String, withRepeat: Boolean): ProgrammingExercise = {
    val rules = ProgrammingEditorConfig(
      allowedDependencies = Seq(KnownDependencies.turtle),
      allowedStructures = if withRepeat then Set(ProgramStructure.Repeat) else Set.empty,
      allowedCommands = Some(Set("forward", "turnLeft").map(BeCallableReference.turtle)))
    val start = ProgrammingState.fromRaw(
      "public class Main { public static void main(String[] args) { Turtle.forward(100); Turtle.turnLeft(90); Turtle.forward(100); } }",
      Java, Set(KnownDependencies.turtle)).toSnapStructured
    val target = TurtleGraphic(Seq.fill(4)(Seq(TurtleCommand.Forward(100.0), TurtleCommand.Left(90.0))).flatten)
    val instructionId = LanguageMapContentId("embroideryWorkbook/" + instruction)
    val checks = Option.when(withRepeat)(ProgramStructureGrader(
      ProgramStructureRequirement.UsesLoop, id + "-repeat", LanguageMapContentId("embroideryWorkbook/repeatRequired"))).toSeq
    ProgrammingExercise.recreateTurtleShape(id, start, target, editorConfig = rules,
      graders = ProgrammingGraders(checks), instructionText = Some(instructionId))
  }

  private lazy val towerMatchings: Seq[MatchingInteraction] = {
    def label(key: String) = LanguageMapContentId("embroideryWorkbook/" + key)
    val square = "for _ in range(4):\n    forward(25)\n    left(90)\n"
    def tower(step: String): String =
      "for _ in range(5):\n" + (square + step).linesIterator.map("    " + _).mkString("\n") + "\n"
    def moveUp(distance: Double) = s"left(90)\npenup()\nforward($distance)\npendown()\nright(90)\n"
    val programs = Seq(
      tower(moveUp(25)),
      (square + moveUp(25)) * 5,
      tower(moveUp(25) + "left(9)\n"),
      tower("left(9)\n"),
      tower(moveUp(50)),
      tower("left(99)\npenup()\nforward(25)\npendown()\nright(9)\nright(90)\n")
    ).map(code => ProgrammingState.fromRaw(code, Python, Set(KnownDependencies.turtle)))
    def drawing(program: ProgrammingState) = TurtleGraphic(program.toBeExpression.turtleCommandExecutionInfo.completedCommands)
    val overlap = ProgrammingState.fromRaw(tower(moveUp(12.5)), Python, Set(KnownDependencies.turtle))
    // Each matching numbers its programs 1, 2, 3 and letters its drawings A, B, C in display order.
    def matchingPrograms(indices: Seq[Int]) = indices.zipWithIndex.map { (index, position) =>
      MatchingContent.Program(label(s"towerProgram${position + 1}"), programs(index))
    }
    def drawings(states: Seq[ProgrammingState]) = states.zip(Seq("A", "B", "C")).map { (state, letter) =>
      MatchingContent.Drawing(label("towerDrawing" + letter), drawing(state))
    }
    Seq(
      MatchingInteraction("embroidery-tower-spacing", Some(label("towerMatchingInstruction")),
        matchingPrograms(Seq(0, 1, 4)), drawings(Seq(programs(0), programs(4), overlap)), Some(Seq(0, 0, 1))),
      MatchingInteraction("embroidery-tower-rotation", Some(label("towerRotationInstruction")),
        matchingPrograms(Seq(2, 3, 5)), drawings(Seq(programs(3), programs(5), programs(2))), Some(Seq(2, 0, 1))))
  }

  private def diagonalTowerExercise: ProgrammingExercise = {
    val rules = ProgrammingEditorConfig(
      allowedDependencies = Seq(KnownDependencies.turtle),
      allowedStructures = Set(ProgramStructure.Repeat, ProgramStructure.Operators),
      allowedCommands = Some(Set("forward", "left", "right", "penup", "pendown").map(BeCallableReference.turtle)))
    val start = ProgrammingState.fromRaw(
      "for _ in range(5):\n    for _ in range(4):\n        forward(50)\n        left(90)\n",
      Python, Set(KnownDependencies.turtle)).toSnapStructured
    val square = Seq.fill(4)(Seq(TurtleCommand.Forward(50.0), TurtleCommand.Left(90.0))).flatten
    // Half a side along each axis puts the next origin at the previous square's centre (45 degrees).
    val toCentre = Seq(TurtleCommand.PenUp, TurtleCommand.Forward(25.0), TurtleCommand.Left(90.0),
      TurtleCommand.Forward(25.0), TurtleCommand.Right(90.0), TurtleCommand.PenDown)
    val target = TurtleGraphic(Seq.fill(5)(square ++ toCentre).flatten)
    ProgrammingExercise.recreateTurtleShape("embroidery-diagonal-tower", start, target,
      editorConfig = rules, instructionText = Some(LanguageMapContentId("embroideryWorkbook/diagonalTowerInstruction")))
  }

  private def squareFlowerExercise: ProgrammingExercise = {
    val rules = ProgrammingEditorConfig(
      allowedDependencies = Seq(KnownDependencies.turtle),
      allowedStructures = Set(ProgramStructure.Repeat, ProgramStructure.Operators),
      allowedCommands = Some(Set("forward", "left", "right", "setheading", "goto", "clear")
        .map(BeCallableReference.turtle)))
    val start = ProgrammingState.fromRaw(
      "left(45)\nfor _ in range(4):\n    forward(100)\n    left(90)\n",
      Python, Set(KnownDependencies.turtle)).toSnapStructured
    val square = Seq.fill(4)(Seq(TurtleCommand.Forward(100.0), TurtleCommand.Right(90.0))).flatten
    // Snap's directions 135 and 180 mean -45 and -90 in the shared mathematical heading convention.
    val petals = Seq.fill(6)(square :+ TurtleCommand.Right(60.0)).flatten
    val target = TurtleGraphic(Seq(TurtleCommand.SetHeading(-45.0)) ++ petals ++
      Seq(TurtleCommand.SetHeading(-90.0), TurtleCommand.Forward(250.0)))
    ProgrammingExercise.recreateTurtleShape("embroidery-square-flower", start, target,
      editorConfig = rules, instructionText = Some(LanguageMapContentId("embroideryWorkbook/squareFlowerInstruction")))
  }

  private def hexagonTowerExercise: ProgrammingExercise = {
    val rules = ProgrammingEditorConfig(
      allowedDependencies = Seq(KnownDependencies.turtle),
      allowedStructures = Set(ProgramStructure.Repeat, ProgramStructure.Operators),
      allowedCommands = Some(Set("forward", "left", "right", "setheading", "penup", "pendown", "goto", "clear")
        .map(BeCallableReference.turtle)))
    val start = ProgrammingState.fromRaw(
      "setheading(30)\nfor _ in range(6):\n    forward(50)\n    left(60)\n",
      Python, Set(KnownDependencies.turtle)).toSnapStructured
    val hexagon = Seq.fill(6)(Seq(TurtleCommand.Forward(50.0), TurtleCommand.Left(60.0))).flatten
    // A point-up regular hexagon is two side lengths high; its next bottom tip touches the preceding top tip.
    val nextTip = Seq(TurtleCommand.PenUp, TurtleCommand.Left(60.0), TurtleCommand.Forward(100.0),
      TurtleCommand.Right(60.0), TurtleCommand.PenDown)
    val target = TurtleGraphic(Seq(TurtleCommand.SetHeading(30.0)) ++
      Seq.fill(3)(hexagon ++ nextTip).flatten)
    ProgrammingExercise.recreateTurtleShape("embroidery-hexagon-tower", start, target,
      editorConfig = rules, instructionText = Some(LanguageMapContentId("embroideryWorkbook/hexagonTowerInstruction")))
  }

  private def hexagonSpiralExercise: ProgrammingExercise = {
    val rules = ProgrammingEditorConfig(
      allowedDependencies = Seq(KnownDependencies.turtle),
      allowedStructures = Set(ProgramStructure.Repeat, ProgramStructure.Functions, ProgramStructure.Variables,
        ProgramStructure.Operators),
      allowedCommands = Some(Set("forward", "left", "right", "penup", "pendown", "clear").map(BeCallableReference.turtle)))
    val start = ProgrammingState.fromRaw(
      "def hexagon(side: float) -> None:\n    for _ in range(6):\n        forward(side)\n        left(60)\n\n\n" +
        "def main() -> None:\n    hexagon(200)\n\n\nmain()\n",
      Python, Set(KnownDependencies.turtle)).toSnapStructured
    def hexagon(side: Double) = Seq.fill(6)(Seq(TurtleCommand.Forward(side), TurtleCommand.Left(60.0))).flatten
    // Round numbers for 7th graders: 10 % along the side, 5 degrees and 5 % smaller keep each new hexagon's corners
    // within about 0.1 % of a side from the previous hexagon's sides, so they look as if they touch.
    val sides = Iterator.iterate(200.0)(_ * 0.95).take(40).toSeq
    val target = TurtleGraphic(sides.flatMap(side =>
      hexagon(side) ++ Seq(TurtleCommand.Forward(side / 10), TurtleCommand.Left(5.0))))
    ProgrammingExercise.recreateTurtleShape("embroidery-hexagon-spiral", start, target,
      editorConfig = rules, instructionText = Some(LanguageMapContentId("embroideryWorkbook/hexagonSpiralInstruction")))
  }

  private lazy val firstSection: WorkbookSection = {
    section(
      "Section1",
      "embroideryWorkbook/sec1Title",
      List(
        container("embroideryWorkbook/introSquareTitle", List(
          contentDisplay("embroideryWorkbook/introSquareInstruction"),
          squareExercise("embroidery-square-commands", "introSquareInstruction", withRepeat = false),
          contentDisplay("embroideryWorkbook/introRepeatInstruction"),
          squareExercise("embroidery-square-repeat", "introRepeatInstruction", withRepeat = true),
          contentChoice("embroidery-repeat-benefits", LanguageMapContentId("embroideryWorkbook/repeatBenefitsQuestion"),
            Seq("repeatBenefitTyping", "repeatBenefitChanges", "repeatBenefitSpeed", "repeatBenefitCount")
              .map(key => LanguageMapContentId("embroideryWorkbook/" + key)),
            allowMultiple = true, expected = Some(Seq(0, 1, 3)))
        )),
        container("embroideryWorkbook/towerMatchingTitle", List(towerMatchings(0))),
        container("embroideryWorkbook/diagonalTowerTitle", List(
          contentDisplay("embroideryWorkbook/diagonalTowerInstruction"), diagonalTowerExercise)),
        container("embroideryWorkbook/towerRotationTitle", List(towerMatchings(1))),
        container("embroideryWorkbook/squareFlowerTitle", List(
          contentDisplay("embroideryWorkbook/squareFlowerInstruction"), squareFlowerExercise)),
        container("embroideryWorkbook/hexagonTowerTitle", List(
          contentDisplay("embroideryWorkbook/hexagonTowerInstruction"), hexagonTowerExercise)),
      )
    )
  }

  private def key(name: String) = LanguageMapContentId("embroideryWorkbook/" + name)

  private def pythonTurtle(code: String): ProgrammingState =
    ProgrammingState.fromRaw(code, Python, Set(KnownDependencies.turtle))

  /** A recreation task whose target is the drawing of `solution`; both programs are typed Python. */
  private def recreateFromSolution(id: String, task: String, start: String, solution: String,
      structures: Set[ProgramStructure], commands: Set[String]): ProgrammingExercise = {
    val rules = ProgrammingEditorConfig(
      allowedDependencies = Seq(KnownDependencies.turtle),
      allowedStructures = structures,
      allowedCommands = Some(commands.map(BeCallableReference.turtle)))
    val target = TurtleGraphic(pythonTurtle(solution).toBeExpression.turtleCommandExecutionInfo.completedCommands)
    ProgrammingExercise.recreateTurtleShape(id, pythonTurtle(start).toSnapStructured, target,
      editorConfig = rules, instructionText = Some(key(task)))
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
  private val ring =
    "def ring(radius: int) -> None:\n    penup()\n    right(90)\n    forward(radius)\n    left(90)\n    pendown()\n" +
      "    circle(radius)\n    penup()\n    left(90)\n    forward(radius)\n    right(90)\n    pendown()\n"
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
    val diagonalSquares = "    left(45)\n    for _ in range(4):\n" +
      Seq(25, 50, 75, 100).map(length => s"        square($length)\n").mkString + skip(100)
    val squaresAndDots = "    for _ in range(6):\n        square(40)\n" + skip(80) + "        ring(10)\n" + skip(40) +
      "        left(60)\n"
    val fourPolygons = (3 to 6).map(corners => s"    polygon($corners, 30)\n" + skip(70, 1)).mkString
    section(
      "Section2",
      "embroideryWorkbook/sec2Title",
      List(
        taskContainer("squareFunctionTitle", "functionsIntro", "squareFunctionTask", recreateFromSolution(
          "embroidery-square-function", "squareFunctionTask",
          program("def square() -> None:\n    forward(80)\n    left(90)\n    forward(80)\n")(squareRosette),
          program(squareOf80)(squareRosette), functionStructures, moves)),
        taskContainer("squareParameterTitle", "parametersIntro", "squareParameterTask", recreateFromSolution(
          "embroidery-square-parameter", "squareParameterTask",
          program("def square(length: int) -> None:\n    forward(length)\n    left(90)\n    forward(length)\n")(
            diagonalSquares),
          program(squareWithLength)(diagonalSquares), functionStructures, moves)),
        taskContainer("squaresAndDotsTitle", "callsIntro", "squaresAndDotsTask", recreateFromSolution(
          "embroidery-squares-and-dots", "squaresAndDotsTask",
          program(squareWithLength, ring)("    square(40)\n"),
          program(squareWithLength, ring)(squaresAndDots), functionStructures, moves + "circle")),
        taskContainer("polygonsTitle", "yourTurnIntro", "polygonsTask", recreateFromSolution(
          "embroidery-polygons", "polygonsTask",
          program("def polygon(corners: int, length: int) -> None:\n    pass\n")(
            Seq(3, 4).map(corners => s"    polygon($corners, 30)\n" + skip(50, 1)).mkString),
          program(polygon("int"))(fourPolygons), functionStructures, moves))
      )
    )
  }

  private lazy val thirdSection: WorkbookSection = {
    def countedPolygons(until: Int) =
      s"    for n in range(2, $until):\n        polygon(n + 1, 30)\n" + skip(100)
    def magicPolygons(start: Int, count: Int, step: String) =
      s"    magic: int = $start\n    for _ in range($count):\n        polygon(magic, 300 / magic)\n" +
        s"        magic = $step\n" + skip(130)
    section(
      "Section3",
      "embroideryWorkbook/sec3Title",
      List(
        taskContainer("countedPolygonsTitle", "patternsIntro", "countedPolygonsTask", recreateFromSolution(
          "embroidery-counted-polygons", "countedPolygonsTask",
          program(polygon("int"))(countedPolygons(4)), program(polygon("int"))(countedPolygons(10)), variableStructures, moves)),
        container("embroideryWorkbook/magicTitle", List(
          contentDisplay("embroideryWorkbook/magicTask"),
          recreateFromSolution("embroidery-magic-polygons", "magicTask",
            program(polygon("float"))(magicPolygons(4, 4, "magic + 2")),
            program(polygon("float"))(magicPolygons(3, 5, "magic + magic")),
            variableStructures, moves))),
        container("embroideryWorkbook/hexagonSpiralTitle", List(
          contentDisplay("embroideryWorkbook/hexagonSpiralInstruction"), hexagonSpiralExercise))
      )
    )
  }

  private lazy val fourthSection: WorkbookSection =
    section(
      "Section4",
      "embroideryWorkbook/sec4Title",
      List(
        container("embroideryWorkbook/sec4Ex1Title", List(

          contentDisplay("embroideryWorkbook/sec4Ex1Instr1"),

          contentDisplay("embroideryWorkbook/analyzeProgramTask"),
          createExploreExerciseDownloadInteraction("parameter_error"),

          contentDisplay("embroideryWorkbook/sec4Ex1Instr2"),
          createTextInput(),

          contentDisplay("embroideryWorkbook/sec4Ex1Instr3"),
          createTextInput(),

          contentDisplay("embroideryWorkbook/sec4Ex1Instr4"),
          checklist("embroideryWorkbook/confirmTaskDone"),

          contentDisplay("embroideryWorkbook/sec4Ex1Instr5"),
          createTextInput(),

          contentDisplay("embroideryWorkbook/sec4Ex1Instr6"),
          createTextInput(),
        )),
        container("embroideryWorkbook/sec4Ex2Title", List(

          contentDisplay("embroideryWorkbook/recreateShapeWithCountingTask"),
          createRecreateShapeUploadInteraction("houses_larger"),

          contentDisplay("embroideryWorkbook/recreateShapeWithCountingTask"),
          createRecreateShapeUploadInteraction("circles_larger"),
        ))
      )
    )

  private lazy val introSection: WorkbookSection =
    section(
      "SectionIntro",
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
      "Section5",
      "embroideryWorkbook/sec5Title",
      List(
        container("embroideryWorkbook/sec5Ex1Title", List(
          contentDisplay("embroideryWorkbook/sec5Ex1Instr1"),
          //HtmlButtonElement.withTextLabel(fullInfo, "embroideryWorkbook/downloadWorkbookButton", _ => DownloadHelper.downloadFromUrl("workbook.pdf", URL("https://evadid.it/edusquirrel/resources/workbookpdfs/20250402StickmaschineArbeitsheft.pdf")))
        ))
      ))

  private lazy val sixthSection: WorkbookSection =
    section(
      "Section6",
      "embroideryWorkbook/sec6Title",
      List(
        container(
          "embroideryWorkbook/sec6Ex1Title",
          List(contentDisplay("embroideryWorkbook/sec6Ex1Instr1"),
          ))
      ))

  private lazy val finalSection: WorkbookSection =
    section(
      "Section7",
      "embroideryWorkbook/sec7Title",
      List(
        container("embroideryWorkbook/sec7Ex1Title",
          List(
            contentDisplay("embroideryWorkbook/sec7Ex1Instr1"),
            contentDisplay("embroideryWorkbook/sec7Ex1Instr2"),
            contentDisplay("embroideryWorkbook/sec7Ex1Instr3"),
            contentDisplay("embroideryWorkbook/sec7Ex1Instr4"),
            createRecreateShapeUploadInteraction("empty"),
          ))
      ))

}
