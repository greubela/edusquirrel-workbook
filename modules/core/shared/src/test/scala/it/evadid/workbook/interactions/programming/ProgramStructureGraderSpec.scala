package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.workbook.sync.UpdateImportance

import munit.FunSuite
import it.evadid.vm.conversion.intrinsics.TurtleIntrinsics
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.*
import ProgramStructureRequirement.*
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateTextBased}
import it.evadid.workbook.abstractions.grading.GradingStatus
import it.evadid.workbook.support.TestExecutionContext
import scala.concurrent.{ExecutionContext, Future}

class ProgramStructureGraderSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private def grade(state: ProgrammingState, requirement: ProgramStructureRequirement) =
    ProgramStructureGrader(requirement, "structure", LanguageMapContentId("test/structure"))
      .gradeStateSafe(state, true, UpdateImportance.MAJOR, TestExecutionContext())

  test("comments and strings do not satisfy structural requirements") {
    val source = ProgrammingStateTextBased.fromRaw("# def quadrat(distanz): for i in range(4):\nforward(100)", Python)
    Future.traverse(Seq(UsesLoop, DefinesFunction("quadrat", Seq("distanz")))) { requirement =>
      grade(source, requirement).map(result => assertEquals(result.gradingStatus, GradingStatus.Incorrect))
    }
  }

  test("nested loops and named parameters are recognized in Python and Snap") {
    val source = ProgrammingStateTextBased.fromRaw("def quadrat(distanz):\n    for i in range(4):\n        forward(distanz)\n        right(90)\nfor j in range(5):\n    quadrat(100)", Python)
    Future.traverse(Seq(source, source.toSnapStructured)) { state =>
      Future.traverse(Seq(UsesLoop, DefinesFunction("quadrat", Seq("distanz")))) { requirement =>
        grade(state, requirement).map(result => assertEquals(result.gradingStatus, GradingStatus.Correct))
      }
    }
  }

  test("manual constraints reject loops, helpers and additional turtle commands independently") {
    val cases = Seq(
      ProgrammingStateTextBased.fromRaw("for i in range(4):\n    forward(100)", Python) -> NoLoops,
      ProgrammingStateTextBased.fromRaw("def quadrat():\n    forward(100)\nquadrat()", Python) -> NoFunctions,
      ProgrammingStateTextBased.fromRaw("penup()\nforward(100)", Python) -> OnlyCommands(Seq("forward", "right")))
    Future.traverse(cases)((state, requirement) => grade(state, requirement).map(result =>
      assertEquals(result.gradingStatus, GradingStatus.Incorrect)))
  }

  test("unused code neither satisfies nor violates structural requirements or command limits, in every language") {
    // `unused_code` is the reserved name of code that never runs (Snap's scripts without a startup hat).
    val python = ProgrammingStateTextBased.fromRaw(
      "def unused_code():\n    for i in range(2):\n        forward(10)\n        pen_up()\nforward(10)", Python)
    val penUp = TurtleCommandUsageGrader(TurtleIntrinsics.named("pen_up").get.name, 0, CommandUsageMeasure.OccurrencesInCode, "pen-up")
    Future.traverse(Seq(python, python.toSnapStructured, python.toJavaState)) { state =>
      val expected = Seq(UsesLoop -> GradingStatus.Incorrect, NoLoops -> GradingStatus.Correct,
        OnlyCommands(Seq("forward")) -> GradingStatus.Correct)
      Future.traverse(expected)((requirement, status) => grade(state, requirement).map(result =>
        assertEquals(result.gradingStatus, status, clues(requirement, state)))).flatMap { _ =>
        penUp.gradeStateSafe(state, true, UpdateImportance.MAJOR, TestExecutionContext())
          .map(result => assertEquals(result.gradingStatus, GradingStatus.Correct, clues(state)))
      }
    }
  }

  test("unparsable source reports an error instead of passing absence requirements") {
    grade(ProgrammingStateTextBased.fromRaw("def ???", Python), NoLoops).map(result => assert(result.gradingStatus.isError))
  }
}
