package it.evadid.workbook.content

import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.workbook.content.test.CreateEmbroideryPreviewWorkbook
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.workbook.interactions.programming.findLine.FindLineProgrammingExercise
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleStitchRecreateShapeInteractionLegacy
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.sync.UpdateImportance
import munit.FunSuite

import scala.concurrent.{ExecutionContext, Future}

class EmbroideryExplorationsSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val workbooks = Seq(CreateEmbroideryWorkbook(), CreateEmbroideryPreviewWorkbook()).map(_.createWorkbook)

  private def exercises(id: String => Boolean) = workbooks.flatMap(_.allInteractionsInThisInstance).collect {
    case exercise: ProgrammingExercise if id(exercise.elementId) => exercise
  }

  /** The changes of explored programs and the fixed error. */
  private val changes = exercises(_.contains("-change-"))

  test("both workbooks explore programs as find-line exercises whose highlighted line the program draws") {
    val explored = workbooks.flatMap(_.allInteractionsInThisInstance).collect { case exercise: FindLineProgrammingExercise => exercise }
    assert(explored.map(_.elementId).count(_.contains("explore-")) == 6, explored.map(_.elementId))
    explored.foreach(exercise => assert(exercise.lineIndex <
      TurtleGraphic(exercise.program.toBeExpression.turtleCommandExecutionInfo.completedCommands).renderLines.size, exercise.elementId))
  }

  test("only the masterpiece is still uploaded from TurtleStitch") {
    assertEquals(workbooks.flatMap(_.allInteractionsInThisInstance).count(_.isInstanceOf[TurtleStitchRecreateShapeInteractionLegacy]), 1)
  }

  test("each change accepts the changed program in Python and Snap and rejects the program it starts from") {
    assertEquals(changes.size, 8, changes.map(_.elementId))
    Future.traverse(changes) { exercise =>
      val changed = exercise.graders.sampleSolution.getOrElse(fail(exercise.elementId))

      def grades(state: ProgrammingState) = Future.traverse(exercise.gradingElements)(_.gradeStateSafe(state, true,
        UpdateImportance.MAJOR, ExecutionContextInformation.default)).map(_.map(_.gradingStatus))

      for {
        correct <- Future.traverse(Seq(changed, changed.toSnapStructured))(grades)
        initial <- grades(exercise.defaultValue)
      } yield {
        correct.foreach(results => assert(results.forall(_.isCorrect), clues(exercise.elementId, results)))
        assert(initial.exists(!_.isCorrect), exercise.elementId)
      }
    }
  }
}
