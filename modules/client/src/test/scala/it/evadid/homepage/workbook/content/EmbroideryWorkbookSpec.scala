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
}
