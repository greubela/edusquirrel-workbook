package it.evadid.workbook.interactions.programming.forms

import it.evadid.core.datastructures.language.AppLanguage.{Python, SnapLanguage}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.core.datastructures.state.State
import it.evadid.distribution.clients.ExecutionClientChain
import it.evadid.vm.execution.{ModuleInputs, ProgramEntry, ProgramRunRequest}
import it.evadid.vm.execution.turtle.{TurtleCommand, TurtleGraphic}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{RecreateShapeGrader, ShapeComparison, ShapeTarget, TurtleDrawingScenes}
import it.evadid.workbook.abstractions.grading.{GradingImportance, Verdict}
import it.evadid.workbook.support.TestExecutionContext
import munit.FunSuite

import scala.concurrent.{ExecutionContext, Future}

class ProgramFormsSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private def program(code: String) = ProgrammingState.fromRaw(code, Python, Set(KnownDependencies.turtle))

  private val corner = Seq(TurtleCommand.Forward(50.0), TurtleCommand.Left(90.0), TurtleCommand.Forward(50.0))

  test("a drawing and its comparison with a target are the scenes of what the program draws") {
    val forms = ProgramForms(ProgramFormCommands.execution)
    val state = program("from turtle import *\n\nforward(50)\nleft(90)\nforward(50)\n")
    for {
      drawing <- forms.drawing(state)
      comparison <- forms.comparison(state, ProgramEntry.start, TurtleGraphic(corner), ShapeComparison())
    } yield {
      assertEquals(drawing, Right(TurtleDrawingScenes.drawingScene(corner).toOption.get))
      assertEquals(comparison, Right(TurtleDrawingScenes.assess(TurtleGraphic(corner), TurtleGraphic(corner), ShapeComparison()).toOption.get))
      assert(comparison.exists(_.verdict.isCorrect))
    }
  }

  test("a program draws what the inputs of its run give") {
    val state = program("from turtle import *\n\nforward(int(input()))\n")
    ProgramForms(ProgramFormCommands.execution).drawing(state, ProgramRunRequest(inputs = ModuleInputs(lines = Vector("50")))).map(drawing =>
      assertEquals(drawing, Right(TurtleDrawingScenes.drawingScene(Seq(TurtleCommand.Forward(50.0))).toOption.get)))
  }

  test("a grader judges an answer by the comparison its preview shows, made once") {
    val compared = State(0)
    val comparing = ProgramFormCommands.drawingComparison.toLocalExecutionClient { (request, _) =>
      compared.update(_ + 1)
      Future(TurtleDrawingScenes.assess(request.drawing, request.target, request.comparison).left.map(_.text))
    }
    val context = new TestExecutionContext() {
      override lazy val programs: ProgramForms = ProgramForms(ExecutionClientChain(List(comparing, ProgramFormCommands.execution)))
    }
    val state = program("from turtle import *\n\nforward(50)\n")
    for {
      shown <- context.programs.comparison(state, ProgramEntry.start, TurtleGraphic(corner), ShapeComparison())
      graded <- RecreateShapeGrader(ShapeTarget.Drawing(TurtleGraphic(corner)), GradingImportance.REQUIRED_TEST).resultFor(state, context)
    } yield {
      assertEquals(graded.verdict, Some(Verdict.PartiallyCorrect))
      assertEquals(shown.map(_.verdict).toOption, graded.verdict)
      assertEquals(compared.now(), 1)
    }
  }

  test("equal runs of a program that is no answer are one run") {
    val forms = ProgramForms(ProgramFormCommands.execution)
    val state = program("from turtle import *\n\nforward(50)\n")
    for {
      run <- forms.run(state, ProgramRunRequest.graded())
      again = forms.run(state, ProgramRunRequest.graded())
      shared <- again
    } yield {
      assertEquals(run.completedTurtleCommands.toList, List(TurtleCommand.Forward(50.0)))
      assert(run eq shared, "kept")
    }
  }

  test("an unreadable program has a reason instead of a drawing") {
    ProgramForms(ProgramFormCommands.execution).drawing(program("def broken(:\n")).map(drawing => assert(drawing.isLeft, drawing.toString))
  }

  test("a program is shown in a language, and the same request again is answered without another job") {
    val forms = ProgramForms(ProgramFormCommands.execution)
    val state = program("from turtle import *\n\nforward(50)\n")
    for {
      shown <- forms.code(state, SnapLanguage)
      again = forms.code(state, SnapLanguage)
    } yield {
      assertEquals(shown, ShownCode.entry(state, SnapLanguage))
      assert(again.isCompleted, "kept")
    }
  }
}
