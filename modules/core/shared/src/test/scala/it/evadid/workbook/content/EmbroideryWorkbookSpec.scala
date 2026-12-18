package it.evadid.workbook.content

import it.evadid.core.datastructures.language.{ContentView, DrawingSource, ProgramSource}

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.workbook.abstractions.grading.GradingStatus
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.elements.structure.ExerciseContainer
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.interactions.matching.MatchingInteraction
import it.evadid.workbook.interactions.programming.{ProgramStructure, ProgrammingExercise, ProgrammingPermissionsGrader}
import it.evadid.workbook.interactions.programming.findLine.{ChosenStatement, FindLineAnswer, FindLineProgrammingExercise, WrittenStatements}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.sync.UpdateImportance
import munit.FunSuite
import scala.concurrent.{ExecutionContext, Future}

class EmbroideryWorkbookSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private lazy val workbook = CreateEmbroideryWorkbook().createWorkbook
  private lazy val introduction = workbook.sections(1).groupElements.collectFirst {
    case container: ExerciseContainer => container
  }.get
  private lazy val tasks = introduction.containerContent.collect { case task: ProgrammingExercise => task }
  private lazy val choice = introduction.containerContent.collectFirst {
    case task: WorkbookContentChoiceInteraction => task
  }.get
  private val square = "forward(100)\nleft(90)\n" * 4
  private val repeated = "for _ in range(4):\n    forward(100)\n    left(90)\n"

  private def grades(task: ProgrammingExercise, code: String) = {
    val state = ProgrammingState.fromRaw(code, Python, task.defaultValue.availableDependencies)
    Future.traverse(task.gradingElements)(_.gradeStateSafe(state, true, UpdateImportance.MAJOR,
      ExecutionContextInformation.default)).map(_.map(_.gradingStatus))
  }

  test("the first container contains two instructions directly followed by their drawing tasks, then a multiple choice") {
    assertEquals(introduction.containerContent.map {
      case _: ContentDisplay => "instruction"
      case _: ProgrammingExercise => "drawing"
      case _: WorkbookContentChoiceInteraction => "choice"
      case other => fail(s"unexpected introductory element: $other")
    }, Seq("instruction", "drawing", "instruction", "drawing", "choice"))
    assertEquals(tasks.map(_.elementId), Seq("embroidery-square-commands", "embroidery-square-repeat"))
    assertEquals(choice.elementId, "embroidery-repeat-benefits")
  }

  test("both tasks start with two 100-unit sides") {
    tasks.foreach(task => assertEquals(task.defaultValue.toBeExpression.turtleCommandExecutionInfo.completedCommands,
      List(TurtleCommand.Forward(100.0), TurtleCommand.Left(90.0), TurtleCommand.Forward(100.0))))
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

  test("multiple choice requires all three real benefits and rejects the speed claim") {
    assertEquals(choice.options.size, 4)
    assertEquals(choice.config.allowMultipleSelected, Some(true))
    val grader = choice.gradingElements.head

    def grade(indices: Seq[Int]) = {
      val state = indices.foldLeft(choice.defaultValue)((state, index) => choice.select(state, index, true))
      grader.gradeStateSafe(state, true, UpdateImportance.MAJOR, ExecutionContextInformation.default).map(_.gradingStatus)
    }

    for {
      correct <- grade(Seq(0, 1, 3))
      partial <- grade(Seq(0, 1))
      wrong <- grade(Seq(0, 1, 2, 3))
    } yield {
      assertEquals(correct, GradingStatus.Correct)
      assertEquals(partial, GradingStatus.PartiallyCorrect)
      assertEquals(wrong, GradingStatus.Incorrect)
    }
  }
  private lazy val towerMatchings = workbook.allChildrenFullSubtree.collect {
    case matching: MatchingInteraction
      if matching.elementId.startsWith("embroidery-tower-") => matching
  }

  private def towerPrograms = {
    import it.evadid.core.datastructures.language.WorkbookContent
    // Spacing shows programs 0, 1, 4 and rotation 2, 3, 5 of the original six; restore that order.
    val shown = towerMatchings.flatMap(_.left).collect { case WorkbookContent.DerivedContent(_, ContentView.Program(ProgramSource.Fixed(state))) => state }
    Seq(0, 1, 3, 4, 2, 5).map(shown)
  }

  test("two matching containers split spacing and rotation, with a half-overlapping spacing distractor") {
    import it.evadid.core.datastructures.language.WorkbookContent
    import it.evadid.vm.code.controlStructures.BeRepeatNr
    assertEquals(towerMatchings.map(_.elementId), Seq("embroidery-tower-spacing", "embroidery-tower-rotation"))
    assertEquals(towerMatchings.map(_.expected), Seq(Some(Seq(0, 0, 1)), Some(Seq(2, 0, 1))))

    def labelKey(content: WorkbookContent): String = content match {
      case WorkbookContent.DerivedContent(WorkbookContent.IdBasedContent(id), ContentView.Program(ProgramSource.Fixed(_))) => id.entryKey
      case WorkbookContent.DerivedContent(WorkbookContent.IdBasedContent(id), ContentView.Drawing(DrawingSource.Fixed(_), _)) => id.entryKey
      case other => fail(s"$other is no named program or drawing")
    }

    assertEquals(towerMatchings.map(_.left.map(labelKey)),
      Seq.fill(2)(Seq("towerprogram1", "towerprogram2", "towerprogram3")))
    assertEquals(towerMatchings.map(_.right.map(labelKey)),
      Seq.fill(2)(Seq("towerdrawinga", "towerdrawingb", "towerdrawingc")))
    towerMatchings.foreach { task =>
      val programs = task.left.collect { case WorkbookContent.DerivedContent(_, ContentView.Program(ProgramSource.Fixed(state))) => state }
      val drawings = task.right.collect { case WorkbookContent.DerivedContent(_, ContentView.Drawing(DrawingSource.Fixed(graphic), _)) => graphic }
      assertEquals(programs.size, 3)
      assertEquals(drawings.size, 3)
      task.expected.get.zipWithIndex.foreach { (target, index) =>
        assertEquals(programs(index).toBeExpression.turtleCommandExecutionInfo.completedCommands,
          drawings(target).toTurtleProgram.toList)
      }
    }
    assertEquals(towerPrograms(0).toBeExpression.expression.subtree.count(_.isInstanceOf[BeRepeatNr]), 2)
    assertEquals(towerPrograms(1).toBeExpression.expression.subtree.count(_.isInstanceOf[BeRepeatNr]), 5)
    val distractor = towerMatchings.head.right.collect { case WorkbookContent.DerivedContent(_, ContentView.Drawing(DrawingSource.Fixed(graphic), _)) => graphic }(2)
    assertEquals(distractor.renderLines.size, 20)
    distractor.renderLines.grouped(4).zipWithIndex.foreach { (square, index) =>
      assertEqualsDouble(square.head.start.x, 0, 1e-7)
      assertEqualsDouble(square.head.start.y, -12.5 * index, 1e-7)
      assertEqualsDouble(square.head.end.y, square.head.start.y, 1e-7)
    }
    assert(!towerMatchings.head.expected.get.contains(2))
    val containers = workbook.sections(1).groupElements.collect { case container: ExerciseContainer => container }
    assertEquals(Seq(containers(1), containers(3)).map(_.containerContent), towerMatchings.map(task => Seq(task)))
  }

  test("tower geometry retains five squares, the fan's common origin, gaps and the parallel 99-degree offset") {
    val graphics = towerPrograms.map { state =>
      TurtleGraphic(
        state.toBeExpression.turtleCommandExecutionInfo.completedCommands)
    }
    graphics.foreach(graphic => assertEquals(graphic.renderLines.size, 20, "pen-up travel must not draw connectors"))
    graphics.zipWithIndex.foreach { (graphic, program) =>
      val squares = graphic.renderLines.grouped(4).toSeq
      squares.zipWithIndex.foreach { (square, index) =>
        val first = square.head
        val degrees = if program == 2 || program == 3 then 9.0 * index else 0.0
        assertEqualsDouble(first.end.x - first.start.x, 25 * math.cos(math.toRadians(degrees)), 1e-7)
        assertEqualsDouble(first.end.y - first.start.y, -25 * math.sin(math.toRadians(degrees)), 1e-7)
        program match {
          case 0 | 1 | 4 =>
            assertEqualsDouble(first.start.x, 0, 1e-7)
            assertEqualsDouble(first.start.y, -(if program == 4 then 50.0 else 25.0) * index, 1e-7)
          case 2 =>
            val previous = (0 until index).map(step => math.toRadians(9.0 * step))
            assertEqualsDouble(first.start.x, previous.map(angle => -25 * math.sin(angle)).sum, 1e-7)
            assertEqualsDouble(first.start.y, previous.map(angle => -25 * math.cos(angle)).sum, 1e-7)
          case 3 =>
            assertEqualsDouble(first.start.x, 0, 1e-7)
            assertEqualsDouble(first.start.y, 0, 1e-7)
          case 5 =>
            assertEqualsDouble(first.start.x, -25 * math.sin(math.toRadians(9)) * index, 1e-7)
            assertEqualsDouble(first.start.y, -25 * math.cos(math.toRadians(9)) * index, 1e-7)
          case _ => ()
        }
      }
    }
    assert(graphics(5).renderLines(4).start.y > -25, "the next parallel square starts slightly below the previous top")
  }

  test("the recreate task between the matchings places each new square at the previous centre") {
    import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.RecreateShapeGrader
    val task = workbook.allChildrenFullSubtree.collectFirst {
      case task: ProgrammingExercise if task.elementId == "embroidery-diagonal-tower" => task
    }.get
    val containers = workbook.sections(1).groupElements.collect { case container: ExerciseContainer => container }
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

  test("the flower follows the second matching and matches the pictured Snap directions and dimensions") {
    import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.RecreateShapeGrader
    val task = workbook.allChildrenFullSubtree.collectFirst {
      case task: ProgrammingExercise if task.elementId == "embroidery-square-flower" => task
    }.get
    val containers = workbook.sections(1).groupElements.collect { case container: ExerciseContainer => container }
    assert(containers(4).containerContent.contains(task), "the flower immediately follows the rotation matching")
    assertEquals(containers.last, containers(4), "the flower closes the section")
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


  test("the find-line task draws the Haus des Nikolaus and highlights the roof's first side") {
    val task = workbook.allChildrenFullSubtree.collectFirst { case task: FindLineProgrammingExercise => task }.get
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
