package it.evadid.homepage.workbook.content

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.homepage.webElements.editor.code.SnapEditor.SnapCodeEditorConfig
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.workbook.abstractions.grading.GradingStatus
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.elements.structure.ExerciseContainer
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.workbook.sync.UpdateImportance
import munit.FunSuite
import scala.concurrent.{ExecutionContext, Future}

class EmbroideryWorkbookSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global
  private lazy val workbook = CreateEmbroideryWorkbook(null).createWorkbook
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

  test("both tasks start with two 100-unit sides and offer only the intended native blocks") {
    tasks.zipWithIndex.foreach { (task, index) =>
      assertEquals(task.defaultValue.toBeExpression.turtleCommandExecutionInfo.completedCommands,
        List(TurtleCommand.Forward(100.0), TurtleCommand.Left(90.0), TurtleCommand.Forward(100.0)))
      val tabs = SnapCodeEditorConfig.forProgramming(task.editorConfig).libraryTabs
      val selectors = tabs.flatMap(_.selectableElements.map(_.id)).toSet
      assertEquals(selectors, Set("receiveGo", "forward", "turnLeft") ++ Option.when(index == 1)("doRepeat"))
      assert(tabs.forall(tab => !tab.includeVariableControls && !tab.includeMakeBlockButton))
    }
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
  private lazy val towerMatching = workbook.allChildrenFullSubtree.collectFirst {
    case matching: it.evadid.workbook.interactions.matching.MatchingInteraction
        if matching.elementId == "embroidery-tower-matching" => matching
  }.get

  test("the next container matches six programs to five distinct outputs and one unused drawing") {
    import it.evadid.workbook.interactions.matching.MatchingContent
    import it.evadid.vm.code.controlStructures.BeRepeatNr
    val task = towerMatching
    val programs = task.left.collect { case MatchingContent.Program(_, state) => state }
    val drawings = task.right.collect { case MatchingContent.Drawing(_, graphic) => graphic }
    assertEquals(programs.size, 6)
    assertEquals(drawings.size, 6)
    assertEquals(task.expected, Some(Seq(1, 1, 5, 0, 4, 3)))
    task.expected.get.zipWithIndex.foreach { (target, index) =>
      assertEquals(programs(index).toBeExpression.turtleCommandExecutionInfo.completedCommands,
        drawings(target).toTurtleProgram.toList, s"program ${index + 1}")
    }
    assertEquals(programs(0).toBeExpression.expression.subtree.count(_.isInstanceOf[BeRepeatNr]), 2)
    assertEquals(programs(1).toBeExpression.expression.subtree.count(_.isInstanceOf[BeRepeatNr]), 5)
    assertEquals(drawings(2).renderLines.size, 20, "the distractor also has five parallel squares")
    drawings(2).renderLines.grouped(4).zipWithIndex.foreach { (square, index) =>
      assertEqualsDouble(square.head.start.x, 25 * math.sin(math.toRadians(9)) * index, 1e-7)
      assertEqualsDouble(square.head.start.y, -25 * math.cos(math.toRadians(9)) * index, 1e-7)
      assertEqualsDouble(square.head.end.y, square.head.start.y, 1e-7)
    }
    assert(!task.expected.get.contains(2))
    assertEquals(drawings.map(_.renderLines).distinct.size, 6)
    val first = workbook.sections(1).groupElements.collect { case container: ExerciseContainer => container }
    assert(first(1).containerContent.contains(task), "the matching immediately follows the square container")
  }

  test("tower geometry retains five squares, the fan's common origin, gaps and the parallel 99-degree offset") {
    import it.evadid.workbook.interactions.matching.MatchingContent
    val graphics = towerMatching.left.collect { case MatchingContent.Program(_, state) =>
      it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGraphic(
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

}
