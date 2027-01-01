package it.evadid.workbook.interactions.programming.forms

import it.evadid.core.datastructures.language.AppLanguage.{Python, SnapLanguage}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.execution.ProgramEntry
import it.evadid.vm.execution.turtle.{TurtleCommand, TurtleGraphic}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{ShapeComparison, TurtleDrawingScenes}
import munit.FunSuite

import scala.concurrent.ExecutionContext

class ProgramFormsSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private def program(code: String) = ProgrammingState.fromRaw(code, Python, Set(KnownDependencies.turtle))

  private val corner = Seq(TurtleCommand.Forward(50.0), TurtleCommand.Left(90.0), TurtleCommand.Forward(50.0))

  test("a drawing and its comparison with a target are the scenes of what the program draws") {
    val forms = ProgramForms(ProgramFormCommands.execution)
    val state = program("forward(50)\nleft(90)\nforward(50)\n")
    for {
      drawing <- forms.drawing(state)
      comparison <- forms.comparison(state, ProgramEntry.start, TurtleGraphic(corner), ShapeComparison())
    } yield {
      assertEquals(drawing, Right(TurtleDrawingScenes.drawingScene(corner).toOption.get))
      assertEquals(comparison, Right(TurtleDrawingScenes.assess(corner, TurtleGraphic(corner), ShapeComparison()).toOption.get))
      assert(comparison.exists(_.matches))
    }
  }

  test("an unreadable program has a reason instead of a drawing") {
    ProgramForms(ProgramFormCommands.execution).drawing(program("def broken(:\n")).map(drawing => assert(drawing.isLeft, drawing.toString))
  }

  test("a program is shown in a language, and the same request again is answered without another job") {
    val forms = ProgramForms(ProgramFormCommands.execution)
    val state = program("forward(50)\n")
    for {
      shown <- forms.code(state, SnapLanguage)
      again = forms.code(state, SnapLanguage)
    } yield {
      assertEquals(shown, ShownCode.entry(state, SnapLanguage))
      assert(again.isCompleted, "kept")
    }
  }
}
