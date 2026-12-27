package it.evadid.workbook.content

import it.evadid.vm.state.ProgramFixtures.drawing
import it.evadid.workbook.elements.{ContentView, DrawingSource, ProgramSource}

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.workbook.abstractions.{ElementId, ExecutionContextInformation}
import it.evadid.workbook.abstractions.grading.GradingStatus
import it.evadid.workbook.interactions.assignment.AssignmentInteraction
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.workbook.interactions.programming.findLine.{ChosenStatement, FindLineAnswer, FindLineProgrammingExercise, WrittenStatements}
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.elements.WorkbookContent
import munit.FunSuite
import scala.concurrent.{ExecutionContext, Future}

class EmbroideryWorkbookSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private lazy val workbook = CreateEmbroideryWorkbook().createWorkbook
  private lazy val tasks = Seq("embroidery-square-commands", "embroidery-square-repeat").map(task)
  private val square = "forward(100)\nleft(90)\n" * 4
  private val repeated = "for _ in range(4):\n    forward(100)\n    left(90)\n"

  private def grades(task: ProgrammingExercise, code: String) = {
    val state = ProgrammingState.fromRaw(code, Python, task.defaultValue.availableDependencies)
    Future.traverse(task.gradingElements)(_.gradeStateSafe(state, true, UpdateImportance.MAJOR,
      ExecutionContextInformation.default)).map(_.map(_.gradingStatus))
  }

  private def initialGrades(task: ProgrammingExercise) = Future.traverse(task.gradingElements)(_.gradeStateSafe(
    task.defaultValue, true, UpdateImportance.MAJOR, ExecutionContextInformation.default)).map(_.map(_.gradingStatus))

  test("the find-line task accepts the written line that draws its highlighted line, and no other") {
    val task = workbook.allChildrenFullSubtree.collectFirst {
      case task: FindLineProgrammingExercise if task.elementId == ElementId("embroidery-find-line-m") => task
    }.get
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

  private def matchingTask(id: String) = workbook.allChildrenFullSubtree.collectFirst {
    case matching: AssignmentInteraction if matching.elementId.text == id => matching
  }.get

  private def shownPrograms(matching: AssignmentInteraction) =
    matching.items.map(_.content).collect { case WorkbookContent.DerivedContent(_, ContentView.Program(ProgramSource.Fixed(state))) => state }

  private def shownDrawings(matching: AssignmentInteraction) =
    matching.categories.collect { case WorkbookContent.DerivedContent(_, ContentView.Drawing(DrawingSource.Fixed(graphic), _)) => graphic }

  private def drawingOf(state: ProgrammingState) = TurtleGraphic(drawing(state))

  test("each matching expects the drawing each of its programs draws") {
    val matchings = Seq("embroidery-polygon-loops", "embroidery-tower-spacing", "embroidery-tower-rotation").map(matchingTask)
    matchings.foreach { task =>
      val programs = shownPrograms(task)
      val drawings = shownDrawings(task)
      assertEquals(programs.size, task.items.size)
      task.expected.get.zipWithIndex.foreach { (target, index) =>
        assertEquals(drawingOf(programs(index)).toTurtleProgram.toList, drawings(target).toTurtleProgram.toList)
      }
    }
  }

  test("the diagonal tower accepts a nested-loop solution and rejects its start and a misplaced square") {
    val task = this.task("embroidery-diagonal-tower")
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

  test("the flower accepts a solution in Python, Snap and Java and rejects it without its stem and its start") {
    val task = this.task("embroidery-square-flower")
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
    case task: ProgrammingExercise if task.elementId.text == id => task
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
        Seq(3, 4, 5, 6).map(corners => s"    polygon($corners, 50)\n").mkString + "\nmain()\n"),
    "embroidery-counted-polygons" ->
      (polygon("int") + "\ndef main() -> None:\n    for n in range(3, 11):\n        polygon(n, 50)\n\nmain()\n"),
    "embroidery-magic-polygons" ->
      (polygon("float") + "\ndef main() -> None:\n    magic: int = 3\n    for _ in range(5):\n        polygon(magic, 300 / magic)\n" +
        "        magic = magic * 2\n" + jump(130, "        ") + "\nmain()\n"),
    "embroidery-hexagon-spiral" ->
      (polygon("float") + "\ndef main() -> None:\n    side: float = 200\n    for _ in range(20):\n" +
        "        polygon(6, side)\n        forward(side * 0.25)\n        left(14)\n        side = side * 0.9\n\nmain()\n")
  )

  sectionSolutions.foreach { (id, solution) =>
    test(s"$id accepts a solution in Python, Snap and Java and rejects its starting program") {
      val exercise = task(id)
      val source = ProgrammingState.fromRaw(solution, Python, exercise.defaultValue.availableDependencies)
      assert(TurtleGraphic(drawing(source)).renderLines.nonEmpty)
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
      "meander" -> (loop(7, key *) + borders),
      "starWreath" -> loop(10, loop(5, "forward(70)", "right(144)"), "penup()", "forward(70)", "pendown()", "right(36)"),
      "iceCrystal" -> loop(6, loop(3, ("forward(40)" +: twig) *), "forward(30)", "forward(-150)", "left(60)"))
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

  test("the outline task accepts its staircase outline in any traversal, without inner lines") {
    val outline = task("embroidery-tower-outline")
    val stairs = "for _ in range(4):\n    right(90)\n    forward(25)\n    left(90)\n    forward(25)\n"
    // Clockwise from the bottom-left corner, with the long sides drawn in one stroke each.
    val clockwise = "left(90)\nforward(50)\n" + stairs + "right(90)\nforward(50)\nright(90)\nforward(50)\n" + stairs +
      "right(90)\nforward(50)\n"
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

  test("the Haus des Nikolaus find-line task maps its highlighted line to the written statement that draws it") {
    val task = workbook.allChildrenFullSubtree.collectFirst {
      case task: FindLineProgrammingExercise if task.elementId == ElementId("find-line-roof") => task
    }.get
    val python = WrittenStatements.of(task.program, Python).toOption.collect { case written: WrittenStatements.Source => written }.get
    val lines = python.text.linesIterator.toVector

    def line(statement: String) = lines.indexWhere(_.trim == statement) + 1

    assertEquals(python.drawing(task.lineIndex), Some(line("forward(side * 0.7)")))
    assert(task.gradingElements.head.isCorrect(FindLineAnswer(Some(ChosenStatement(Python, line("forward(side * 0.7)"))))))
  }

}
