package it.evadid.workbook.content

import it.evadid.workbook.elements.{ContentView, DrawingSource, ProgramSource}

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.workbook.abstractions.grading.GradingStatus
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.elements.structure.{ExerciseContainer, ExerciseSelection}
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.interactions.matching.MatchingInteraction
import it.evadid.workbook.interactions.programming.{ProgramStructure, ProgrammingExercise, ProgrammingPermissionsGrader}
import it.evadid.workbook.interactions.programming.findLine.{ChosenStatement, FindLineAnswer, FindLineProgrammingExercise, WrittenStatements}
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.vm.code.controlStructures.BeRepeatNr
import munit.FunSuite
import scala.concurrent.{ExecutionContext, Future}

class EmbroideryWorkbookSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private lazy val workbook = CreateEmbroideryWorkbook().createWorkbook
  private lazy val containers = workbook.sections(1).groupElements.collect { case container: ExerciseContainer => container }
  private lazy val tasks = Seq("embroidery-square-commands", "embroidery-square-repeat").map(task)
  private lazy val choice = workbook.allChildrenFullSubtree.collectFirst {
    case task: WorkbookContentChoiceInteraction => task
  }.get
  private val square = "forward(100)\nleft(90)\n" * 4
  private val repeated = "for _ in range(4):\n    forward(100)\n    left(90)\n"

  private def grades(task: ProgrammingExercise, code: String) = {
    val state = ProgrammingState.fromRaw(code, Python, task.defaultValue.availableDependencies)
    Future.traverse(task.gradingElements)(_.gradeStateSafe(state, true, UpdateImportance.MAJOR,
      ExecutionContextInformation.default)).map(_.map(_.gradingStatus))
  }

  private def initialGrades(task: ProgrammingExercise) = Future.traverse(task.gradingElements)(_.gradeStateSafe(
    task.defaultValue, true, UpdateImportance.MAJOR, ExecutionContextInformation.default)).map(_.map(_.gradingStatus))

  test("the repetitions section pairs each drawing task with a comprehension task and ends with the flower") {
    def kind(element: Any): String = element match {
      case _: ContentDisplay => "instruction"
      case task: ProgrammingExercise => task.elementId
      case task: FindLineProgrammingExercise => task.elementId
      case task: MatchingInteraction => task.elementId
      case task: WorkbookContentChoiceInteraction => task.elementId
      case other => fail(s"unexpected element: $other")
    }

    assertEquals(containers.map(_.containerContent.map(kind)), Seq(
      Seq("instruction", "embroidery-square-commands", "instruction", "embroidery-find-line-m"),
      Seq("instruction", "embroidery-square-repeat", "embroidery-polygon-loops", "embroidery-repeat-benefits"),
      Seq("instruction", "embroidery-diagonal-tower", "embroidery-tower-spacing"),
      Seq("instruction", "embroidery-tower-outline", "embroidery-tower-rotation"),
      Seq("instruction", "embroidery-square-flower")))
  }

  test("both square tasks start with two 100-unit sides") {
    tasks.foreach(task => assertEquals(task.defaultValue.toBeExpression.turtleCommandExecutionInfo.completedCommands,
      List(TurtleCommand.Forward(100.0), TurtleCommand.Left(90.0), TurtleCommand.Forward(100.0))))
  }

  test("the find-line task draws an M of four lines and highlights its first line down") {
    val task = workbook.allChildrenFullSubtree.collectFirst {
      case task: FindLineProgrammingExercise if task.elementId == "embroidery-find-line-m" => task
    }.get
    val lines = TurtleGraphic(task.program.toBeExpression.turtleCommandExecutionInfo.completedCommands).renderLines
    assertEquals(lines.size, 4)
    // Screen coordinates: y grows downwards. Up, down to the middle, up again, down to the right foot.
    assertEquals(lines.map(line => math.signum(line.end.y - line.start.y)), Seq(-1.0, 1.0, -1.0, 1.0))
    assertEqualsDouble(lines.last.end.x, 100, 1e-7)
    assertEqualsDouble(lines.last.end.y, 0, 1e-7)
    assertEquals(task.lineIndex, 1)
    val python = WrittenStatements.of(task.program, Python).toOption.collect { case written: WrittenStatements.Source => written }.get
    val forwards = python.text.linesIterator.zipWithIndex.collect { case (line, index) if line.trim == "forward(100)" => index + 1 }.toSeq
    assertEquals(forwards.size, 4)
    assertEquals(python.drawing(task.lineIndex), Some(forwards(1)))
    assert(task.gradingElements.head.isCorrect(FindLineAnswer(Some(ChosenStatement(Python, forwards(1))))))
    assert(!task.gradingElements.head.isCorrect(FindLineAnswer(Some(ChosenStatement(Python, forwards(0))))))
  }

  test("the commands-only task accepts a complete square and rejects loops, right turns and incomplete figures") {
    val task = tasks(0)
    for {
      correct <- grades(task, square)
      loop <- grades(task, repeated)
      right <- grades(task, "forward(100)\nright(270)\n" * 4)
      incomplete <- grades(task, "forward(100)\nleft(90)\nforward(100)\n")
    } yield {
      assert(correct.forall(_.isCorrect), clues(correct))
      assert(loop.exists(_ == GradingStatus.Incorrect), clues(loop))
      assert(right.exists(_ == GradingStatus.Incorrect), clues(right))
      assertEquals(incomplete.head, GradingStatus.PartiallyCorrect)
    }
  }

  test("the second task requires a loop as well as a complete square, consistently in Snap, Python and Java") {
    val task = tasks(1)
    val program = ProgrammingState.fromRaw(repeated, Python, task.defaultValue.availableDependencies)
    val states = Seq(program, program.toSnapStructured, program.toJavaState)
    for {
      correct <- Future.traverse(states)(state => Future.traverse(task.gradingElements)(
        _.gradeStateSafe(state, true, UpdateImportance.MAJOR, ExecutionContextInformation.default)))
      unrolled <- grades(task, square)
      incomplete <- grades(task, "for _ in range(3):\n    forward(100)\n    left(90)\n")
    } yield {
      correct.foreach(results => assert(results.forall(_.gradingStatus.isCorrect), clues(results.map(_.gradingStatus))))
      assert(unrolled.exists(_ == GradingStatus.Incorrect), clues(unrolled))
      assertEquals(incomplete.head, GradingStatus.PartiallyCorrect)
    }
  }

  test("multiple choice requires all four real benefits and rejects the speed claim") {
    assertEquals(choice.options.size, 5)
    assertEquals(choice.config.allowMultipleSelected, Some(true))
    val grader = choice.gradingElements.head

    def grade(indices: Seq[Int]) = {
      val state = indices.foldLeft(choice.defaultValue)((state, index) => choice.select(state, index, true))
      grader.gradeStateSafe(state, true, UpdateImportance.MAJOR, ExecutionContextInformation.default).map(_.gradingStatus)
    }

    for {
      correct <- grade(Seq(0, 1, 2, 4))
      partial <- grade(Seq(0, 1))
      wrong <- grade(Seq(0, 1, 2, 3, 4))
    } yield {
      assertEquals(correct, GradingStatus.Correct)
      assertEquals(partial, GradingStatus.PartiallyCorrect)
      assertEquals(wrong, GradingStatus.Incorrect)
    }
  }

  private def matchingTask(id: String) = workbook.allChildrenFullSubtree.collectFirst {
    case matching: MatchingInteraction if matching.elementId == id => matching
  }.get

  private def shownPrograms(matching: MatchingInteraction) =
    matching.left.collect { case WorkbookContent.DerivedContent(_, ContentView.Program(ProgramSource.Fixed(state))) => state }

  private def shownDrawings(matching: MatchingInteraction) =
    matching.right.collect { case WorkbookContent.DerivedContent(_, ContentView.Drawing(DrawingSource.Fixed(graphic), _)) => graphic }

  private def drawingOf(state: ProgrammingState) = TurtleGraphic(state.toBeExpression.turtleCommandExecutionInfo.completedCommands)

  private def loops(state: ProgrammingState) = state.toBeExpression.expression.subtree.count(_.isInstanceOf[BeRepeatNr])

  test("each matching numbers its programs, letters its drawings and expects the drawing each program draws") {
    def labelKey(content: WorkbookContent): String = content match {
      case WorkbookContent.DerivedContent(WorkbookContent.IdBasedContent(id), _) => id.entryKey
      case other => fail(s"$other is no named program or drawing")
    }

    val matchings = Seq("embroidery-polygon-loops", "embroidery-tower-spacing", "embroidery-tower-rotation").map(matchingTask)
    assertEquals(matchings.map(_.expected), Seq(Some(Seq(1, 1, 0)), Some(Seq(0, 0, 1)), Some(Seq(2, 0, 1))))
    matchings.foreach { task =>
      val programs = shownPrograms(task)
      val drawings = shownDrawings(task)
      assertEquals(task.left.map(labelKey), Seq("matchingprogram1", "matchingprogram2", "matchingprogram3"))
      assertEquals(task.right.map(labelKey), Seq("matchingdrawinga", "matchingdrawingb", "matchingdrawingc").take(drawings.size))
      assertEquals(programs.size, task.left.size)
      task.expected.get.zipWithIndex.foreach { (target, index) =>
        assertEquals(drawingOf(programs(index)).toTurtleProgram.toList, drawings(target).toTurtleProgram.toList)
      }
    }
  }

  test("the polygon matching shows the pentagon with and without a loop beside a square") {
    val matching = matchingTask("embroidery-polygon-loops")
    assertEquals(shownDrawings(matching).map(_.renderLines.size), Seq(4, 5))
    assertEquals(shownPrograms(matching).map(loops), Seq(0, 1, 0))
  }

  test("the spacing matching stacks two squares, beside double and half (overlapping) spacing") {
    val matching = matchingTask("embroidery-tower-spacing")
    shownDrawings(matching).zip(Seq(25.0, 50.0, 12.5)).foreach { (drawing, spacing) =>
      assertEquals(drawing.renderLines.size, 8, "pen-up travel must not draw connectors")
      drawing.renderLines.grouped(4).zipWithIndex.foreach { (square, index) =>
        assertEqualsDouble(square.head.start.x, 0, 1e-7)
        assertEqualsDouble(square.head.start.y, -spacing * index, 1e-7)
        assertEqualsDouble(square.head.end.x - square.head.start.x, 25, 1e-7)
      }
    }
  }

  test("the rotation matching turns five squares as a curved tower, a fan around one corner and a parallel tower") {
    val programs = shownPrograms(matchingTask("embroidery-tower-rotation"))
    programs.map(drawingOf).zipWithIndex.foreach { (graphic, program) =>
      assertEquals(graphic.renderLines.size, 20, "pen-up travel must not draw connectors")
      graphic.renderLines.grouped(4).toSeq.zipWithIndex.foreach { (square, index) =>
        val first = square.head
        val degrees = if program == 2 then 0.0 else 9.0 * index
        assertEqualsDouble(first.end.x - first.start.x, 25 * math.cos(math.toRadians(degrees)), 1e-7)
        assertEqualsDouble(first.end.y - first.start.y, -25 * math.sin(math.toRadians(degrees)), 1e-7)
        program match {
          case 0 =>
            val previous = (0 until index).map(step => math.toRadians(9.0 * step))
            assertEqualsDouble(first.start.x, previous.map(angle => -25 * math.sin(angle)).sum, 1e-7)
            assertEqualsDouble(first.start.y, previous.map(angle => -25 * math.cos(angle)).sum, 1e-7)
          case 1 =>
            assertEqualsDouble(first.start.x, 0, 1e-7)
            assertEqualsDouble(first.start.y, 0, 1e-7)
          case _ =>
            assertEqualsDouble(first.start.x, -25 * math.sin(math.toRadians(9)) * index, 1e-7)
            assertEqualsDouble(first.start.y, -25 * math.cos(math.toRadians(9)) * index, 1e-7)
        }
      }
    }
  }

  test("the diagonal tower places each new square at the previous centre") {
    import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.RecreateShapeGrader
    val task = workbook.allChildrenFullSubtree.collectFirst {
      case task: ProgrammingExercise if task.elementId == "embroidery-diagonal-tower" => task
    }.get
    assert(containers(2).containerContent.contains(task))
    val target = task.gradingElements.collectFirst { case grader: RecreateShapeGrader => grader.desiredResult }.get
    assertEquals(target.renderLines.size, 20)
    target.renderLines.grouped(4).zipWithIndex.foreach { (square, index) =>
      assertEqualsDouble(square.head.start.x, 25 * index, 1e-7)
      assertEqualsDouble(square.head.start.y, -25 * index, 1e-7)
      assertEqualsDouble(square.head.end.x - square.head.start.x, 50, 1e-7)
    }
    val solution = "for _ in range(5):\n    for _ in range(4):\n        forward(50)\n        left(90)\n" +
      "    penup()\n    forward(25)\n    left(90)\n    forward(25)\n    right(90)\n    pendown()\n"
    for {
      correct <- grades(task, solution)
      initial <- Future.traverse(task.gradingElements)(_.gradeStateSafe(task.defaultValue, true,
        UpdateImportance.MAJOR, ExecutionContextInformation.default))
      wrong <- grades(task, solution.replace("    forward(25)\n    left(90)", "    forward(50)\n    left(90)"))
    } yield {
      assert(correct.forall(_.isCorrect), clues(correct))
      assert(initial.exists(!_.gradingStatus.isCorrect))
      assert(wrong.exists(!_.isCorrect), clues(wrong))
    }
  }

  test("the flower closes the section's tasks and matches the pictured Snap directions and dimensions") {
    import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.RecreateShapeGrader
    val task = workbook.allChildrenFullSubtree.collectFirst {
      case task: ProgrammingExercise if task.elementId == "embroidery-square-flower" => task
    }.get
    assertEquals(containers.last.containerContent.last, task)
    val target = task.gradingElements.collectFirst { case grader: RecreateShapeGrader => grader.desiredResult }.get
    val start = TurtleGraphic(
      task.defaultValue.toBeExpression.turtleCommandExecutionInfo.completedCommands).renderLines
    assertEquals(start.size, 4, "the start program draws one square standing on a corner")
    start.zip(Seq(45.0, 135.0, 225.0, 315.0)).foreach { (line, degrees) =>
      assertEqualsDouble(line.end.x - line.start.x, 100 * math.cos(math.toRadians(degrees)), 1e-7)
      assertEqualsDouble(line.end.y - line.start.y, -100 * math.sin(math.toRadians(degrees)), 1e-7)
    }
    val lines = target.renderLines
    assertEquals(lines.size, 25)
    lines.take(24).grouped(4).zipWithIndex.foreach { (square, index) =>
      assertEqualsDouble(square.head.start.x, 0, 1e-7)
      assertEqualsDouble(square.head.start.y, 0, 1e-7)
      val radians = math.toRadians(-45 - 60.0 * index)
      assertEqualsDouble(square.head.end.x, 100 * math.cos(radians), 1e-7)
      assertEqualsDouble(square.head.end.y, -100 * math.sin(radians), 1e-7)
      square.foreach(line => assertEqualsDouble(math.hypot(line.end.x - line.start.x, line.end.y - line.start.y), 100, 1e-7))
      assertEqualsDouble(square.last.end.x, 0, 1e-7)
      assertEqualsDouble(square.last.end.y, 0, 1e-7)
    }
    assertEqualsDouble(lines.last.start.x, 0, 1e-7)
    assertEqualsDouble(lines.last.start.y, 0, 1e-7)
    assertEqualsDouble(lines.last.end.x, 0, 1e-7)
    assertEqualsDouble(lines.last.end.y, 250, 1e-7, "the stem points down, as in Snap's heading 180")
    val solution = "setheading(-45)\nfor _ in range(6):\n    for _ in range(4):\n        forward(100)\n        right(90)\n    right(60)\nsetheading(-90)\nforward(250)\n"
    val source = ProgrammingState.fromRaw(solution, Python, task.defaultValue.availableDependencies)
    for {
      correct <- Future.traverse(Seq(source, source.toSnapStructured, source.toJavaState))(state =>
        Future.traverse(task.gradingElements)(_.gradeStateSafe(state, true, UpdateImportance.MAJOR,
          ExecutionContextInformation.default)))
      noStem <- grades(task, solution.replace("forward(250)", "forward(0)"))
      initial <- Future.traverse(task.gradingElements)(_.gradeStateSafe(task.defaultValue, true,
        UpdateImportance.MAJOR, ExecutionContextInformation.default))
    } yield {
      correct.foreach(results => assert(results.forall(_.gradingStatus.isCorrect), clues(results.map(_.gradingStatus))))
      assert(noStem.exists(!_.isCorrect))
      assert(initial.exists(!_.gradingStatus.isCorrect))
    }
  }

  private def task(id: String) = workbook.allChildrenFullSubtree.collectFirst {
    case task: ProgrammingExercise if task.elementId == id => task
  }.get

  private val squareBlock = "def square(length: int) -> None:\n    for _ in range(4):\n        forward(length)\n        left(90)\n"

  private def polygon(lengthType: String) = s"def polygon(corners: int, length: $lengthType) -> None:\n    for _ in range(corners):\n" +
    "        forward(length)\n        left(360 / corners)\n"

  private def jump(distance: Int, indent: String) = s"${indent}penup()\n${indent}forward($distance)\n${indent}pendown()\n"

  /** A solution for each task of the functions and variables sections, as a student could write it. */
  private val sectionSolutions = Seq(
    "embroidery-square-function" ->
      ("def square() -> None:\n    for _ in range(4):\n        forward(80)\n        left(90)\n\n" +
        "def main() -> None:\n    for _ in range(12):\n        square()\n        left(30)\n\nmain()\n"),
    "embroidery-square-heart" -> {
      val nested = "        fourSquares()\n"
      squareBlock + "\ndef fourSquares() -> None:\n    square(25)\n    square(50)\n    square(75)\n    square(100)\n" +
        "\ndef main() -> None:\n    left(45)\n    for _ in range(3):\n" + nested + jump(100, "        ") +
        "    penup()\n    left(180)\n    forward(300)\n    right(90)\n    forward(100)\n    right(90)\n    pendown()\n" +
        "    for _ in range(2):\n" + nested +
        "        penup()\n        left(90)\n        forward(100)\n        right(90)\n        pendown()\n\nmain()\n"
    },
    "embroidery-squares-and-dots" ->
      (squareBlock + "\ndef octagon(length: int) -> None:\n    for _ in range(8):\n        forward(length)\n        right(-45)\n" +
        "\ndef main() -> None:\n    for _ in range(6):\n        square(40)\n" + jump(60, "        ") +
        "        octagon(10)\n" + jump(60, "        ") + "        left(60)\n\nmain()\n"),
    "embroidery-polygons" ->
      (polygon("int") + "\ndef main() -> None:\n" +
        Seq(3, 4, 5, 6).map(corners => s"    polygon($corners, 30)\n" + jump(100, "    ")).mkString + "\nmain()\n"),
    "embroidery-counted-polygons" ->
      (polygon("int") + "\ndef main() -> None:\n    for n in range(3, 11):\n        polygon(n, 30)\n" + jump(100, "        ") +
        "\nmain()\n"),
    "embroidery-magic-polygons" ->
      (polygon("float") + "\ndef main() -> None:\n    magic: int = 3\n    for _ in range(5):\n        polygon(magic, 300 / magic)\n" +
        "        magic = magic * 2\n" + jump(130, "        ") + "\nmain()\n"),
    "embroidery-hexagon-spiral" ->
      (polygon("float") + "\ndef main() -> None:\n    side: float = 200\n    for _ in range(20):\n" +
        "        polygon(6, side)\n        forward(side * 0.25)\n        left(14)\n        side = side * 0.9\n\nmain()\n")
  )

  test("the functions and variables sections consist of their tasks, the spiral closing the variables section") {
    def tasks(section: Int) = workbook.sections(section).groupElements.collect { case container: ExerciseContainer =>
      container.containerContent.collect { case task: ProgrammingExercise => task.elementId }
    }.flatten

    assertEquals(tasks(2) ++ tasks(3), sectionSolutions.map(_._1))
  }

  sectionSolutions.foreach { (id, solution) =>
    test(s"$id accepts a solution in Python, Snap and Java and rejects its starting program") {
      val exercise = task(id)
      val source = ProgrammingState.fromRaw(solution, Python, exercise.defaultValue.availableDependencies)
      assert(TurtleGraphic(source.toBeExpression.turtleCommandExecutionInfo.completedCommands).renderLines.nonEmpty)
      for {
        correct <- Future.traverse(Seq(source, source.toSnapStructured, source.toJavaState))(state =>
          Future.traverse(exercise.gradingElements)(_.gradeStateSafe(state, true, UpdateImportance.MAJOR,
            ExecutionContextInformation.default)))
        initial <- Future.traverse(exercise.gradingElements)(_.gradeStateSafe(exercise.defaultValue, true,
          UpdateImportance.MAJOR, ExecutionContextInformation.default))
      } yield {
        correct.foreach(results => assert(results.forall(_.gradingStatus.isCorrect), clues(results.map(_.gradingStatus))))
        assert(initial.exists(!_.gradingStatus.isCorrect))
      }
    }
  }


  /** A solution for each shape of the optional deepening after the flower, written with repetitions only. */
  private val deepeningSolutions = {
    def loop(times: Int, body: String*) = s"for _ in range($times):\n" + body.flatMap(_.linesIterator).map("    " + _ + "\n").mkString
    def polygon(corners: Int, side: Int) = loop(corners, s"forward($side)", s"left(${360 / corners})")
    val tooth = "left(90)\nforward(20)\nright(90)\nforward(20)\nright(90)\nforward(20)\nleft(90)\nforward(20)"
    // The meander's border lines drawn last and right to left, its keys with the pen lifted back to the base.
    val key = Seq("forward(50)", "penup()", "forward(-40)", "pendown()", "left(90)", "forward(40)", "right(90)", "forward(30)",
      "right(90)", "forward(20)", "right(90)", "forward(10)", "right(90)", "forward(10)", "penup()", "right(90)",
      "forward(20)", "right(90)", "forward(30)", "left(90)", "pendown()")
    val borders = "penup()\ngoto(350, 60)\npendown()\ngoto(0, 60)\npenup()\ngoto(350, -10)\npendown()\ngoto(0, -10)\n"
    val twig = Seq("left(45)", "forward(30)", "forward(-30)", "right(90)", "forward(30)", "forward(-30)", "left(45)")
    Seq(
      "pentagram" -> loop(5, "forward(200)", "right(144)"),
      "octagram" -> loop(8, "forward(200)", "left(-135)"),
      "triangleRosette" -> loop(9, polygon(3, 150), "left(40)"),
      "hexagonRosette" -> loop(12, polygon(6, 60), "left(30)"),
      "pentagonRosette" -> loop(10, polygon(5, 70), "left(36)"),
      "octagonRosette" -> loop(8, polygon(8, 45), "left(45)"),
      "gear" -> loop(10, tooth, "left(36)"),
      "meander" -> (loop(7, key*) + borders),
      "starWreath" -> loop(10, loop(5, "forward(70)", "right(144)"), "penup()", "forward(70)", "pendown()", "right(36)"),
      "iceCrystal" -> loop(6, loop(3, ("forward(40)" +: twig)*), "forward(30)", "forward(-150)", "left(60)"))
  }

  test("an optional deepening of ten shapes follows the flower and allows only what the section taught") {
    val selection = workbook.sections(1).groupElements.last match {
      case selection: ExerciseSelection => selection
      case other => fail(s"unexpected element after the flower: $other")
    }
    assert(selection.optional)
    assertEquals(selection.groupElements.map(_.elementId), deepeningSolutions.map("embroidery-deepening-" + _._1))
    selection.groupElements.foreach { exercise =>
      assertEquals(exercise.editorConfig.allowedStructures, Set(ProgramStructure.Repeat), exercise.elementId)
    }
  }

  deepeningSolutions.foreach { (name, solution) =>
    test(s"the deepening shape $name accepts a solution in Python, Snap and Java and rejects its starting program") {
      val exercise = task("embroidery-deepening-" + name)
      val source = ProgrammingState.fromRaw(solution, Python, exercise.defaultValue.availableDependencies)
      for {
        correct <- Future.traverse(Seq(source, source.toSnapStructured, source.toJavaState))(state =>
          Future.traverse(exercise.gradingElements)(_.gradeStateSafe(state, true, UpdateImportance.MAJOR,
            ExecutionContextInformation.default)))
        initial <- initialGrades(exercise)
      } yield {
        correct.foreach(results => assert(results.forall(_.gradingStatus.isCorrect), clues(results.map(_.gradingStatus))))
        assert(initial.exists(!_.isCorrect), clues(initial))
      }
    }
  }

  test("the outline task follows the diagonal tower and accepts its staircase outline in any traversal, without inner lines") {
    import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.RecreateShapeGrader
    val outline = task("embroidery-tower-outline")
    assert(containers(3).containerContent.contains(outline))
    val target = outline.gradingElements.collectFirst { case grader: RecreateShapeGrader => grader.desiredResult }.get
    val stairs = "for _ in range(4):\n    right(90)\n    forward(25)\n    left(90)\n    forward(25)\n"
    // Clockwise from the bottom-left corner, with the long sides drawn in one stroke each.
    val clockwise = "left(90)\nforward(50)\n" + stairs + "right(90)\nforward(50)\nright(90)\nforward(50)\n" + stairs +
      "right(90)\nforward(50)\n"
    val corners = Seq((0, 0), (50, 0), (50, 25), (75, 25), (75, 50), (100, 50), (100, 75), (125, 75), (125, 100),
      (150, 100), (150, 150), (100, 150), (100, 125), (75, 125), (75, 100), (50, 100), (50, 75), (25, 75), (25, 50),
      (0, 50))
    val points = target.renderLines.flatMap(line => Seq(line.start, line.end)).map(point => (math.round(point.x), -math.round(point.y)))
    assert(corners.forall(corner => points.contains((corner._1.toLong, corner._2.toLong))), clues(points))
    val diagonalSolution = "for _ in range(5):\n    for _ in range(4):\n        forward(50)\n        left(90)\n" +
      "    penup()\n    forward(25)\n    left(90)\n    forward(25)\n    right(90)\n    pendown()\n"
    for {
      correct <- grades(outline, clockwise)
      initial <- initialGrades(outline)
      withInnerLines <- grades(outline, diagonalSolution)
    } yield {
      assert(correct.forall(_.isCorrect), clues(correct))
      assert(initial.exists(!_.isCorrect), clues(initial))
      assert(withInnerLines.exists(!_.isCorrect), clues(withInnerLines))
    }
  }

  test("the find-line task draws the Haus des Nikolaus and highlights the roof's first side") {
    val task = workbook.allChildrenFullSubtree.collectFirst {
      case task: FindLineProgrammingExercise if task.elementId == "find-line-roof" => task
    }.get
    val python = WrittenStatements.of(task.program, Python).toOption.collect { case written: WrittenStatements.Source => written }.get
    val lines = python.text.linesIterator.toVector

    def line(statement: String) = lines.indexWhere(_.trim == statement) + 1
    // Square (4 sides), both diagonals, both roof sides: eight lines.
    assertEquals(TurtleGraphic(task.program.toBeExpression.turtleCommandExecutionInfo.completedCommands).renderLines.size, 8)
    assertEquals(python.drawing(4), Some(line("goto(side, side)")))
    assertEquals(python.drawing(task.lineIndex), Some(line("forward(side * 0.7)")))
    assert(task.gradingElements.head.isCorrect(FindLineAnswer(Some(ChosenStatement(Python, line("forward(side * 0.7)"))))))
  }

  test("the diagonal tower offers no operators, and every task permits console output") {
    val tower = task("embroidery-diagonal-tower")
    assert(!tower.editorConfig.allowedStructures(ProgramStructure.Operators))
    val printing = ProgrammingState.fromRaw("print(\"Haus\")\nforward(50)\n", Python, tower.defaultValue.availableDependencies)
    val permissions = tower.gradingElements.collectFirst { case grader: ProgrammingPermissionsGrader => grader }.get
    assertEquals(permissions.violations(printing), Nil)
  }

}
