package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.workbook.sync.UpdateImportance

import munit.FunSuite
import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.*
import ProgramStructureRequirement.*
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.workbook.support.TestExecutionContext
import it.evadid.vm.execution.{ProgramEntry, ProgramValue}
import scala.concurrent.{ExecutionContext, Future}

class ProgramStructureGraderSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private def grade(state: ProgrammingState, requirement: ProgramStructureRequirement) =
    ProgramStructureGrader(requirement, "structure", LanguageMapContentId("test/structure"))
      .resultFor(state, TestExecutionContext())

  test("comments and strings do not satisfy structural requirements") {
    val source = ProgrammingStateTextBased.fromRaw("from turtle import *\n\n# def quadrat(distanz): for i in range(4):\nforward(100)", Python)
    Future.traverse(Seq(UsesLoop, DefinesFunction("quadrat", Seq("distanz")))) { requirement =>
      grade(source, requirement).map(result => assertEquals(result.verdict, Some(Verdict.Incorrect)))
    }
  }

  test("nested loops and named parameters are recognized in Python and Snap") {
    val source = ProgrammingStateTextBased.fromRaw("from turtle import *\n\ndef quadrat(distanz):\n    for i in range(4):\n        forward(distanz)\n        right(90)\nfor j in range(5):\n    quadrat(100)", Python)
    Future.traverse(Seq(source, source.toSnapStructured)) { state =>
      Future.traverse(Seq(UsesLoop, DefinesFunction("quadrat", Seq("distanz")))) { requirement =>
        grade(state, requirement).map(result => assertEquals(result.verdict, Some(Verdict.Correct)))
      }
    }
  }

  test("manual constraints reject loops, helpers and additional turtle commands independently") {
    val cases = Seq(
      ProgrammingStateTextBased.fromRaw("from turtle import *\n\nfor i in range(4):\n    forward(100)", Python) -> NoLoops,
      ProgrammingStateTextBased.fromRaw("from turtle import *\n\ndef quadrat():\n    forward(100)\nquadrat()", Python) -> NoFunctions,
      ProgrammingStateTextBased.fromRaw("from turtle import *\n\npenup()\nforward(100)", Python) -> OnlyCommands(Seq("forward", "right")))
    Future.traverse(cases)((state, requirement) => grade(state, requirement).map(result =>
      assertEquals(result.verdict, Some(Verdict.Incorrect))))
  }

  test("unused code neither satisfies nor violates structural requirements or command limits, in every language") {
    // `unused_code` is the reserved name of code that never runs (Snap's scripts without a startup hat).
    val python = ProgrammingStateTextBased.fromRaw(
      "from turtle import *\n\ndef unused_code():\n    for i in range(2):\n        forward(10)\n        pen_up()\nforward(10)", Python)
    val penUp = TurtleCommandUsageGrader(TurtleOperations.named("pen_up").map(TurtleOperations.name).get, 0, CommandUsageMeasure.OccurrencesInCode, "pen-up")
    Future.traverse(Seq(python, python.toSnapStructured, python.toJavaState)) { state =>
      val expected = Seq(UsesLoop -> Verdict.Incorrect, NoLoops -> Verdict.Correct,
        OnlyCommands(Seq("forward")) -> Verdict.Correct)
      Future.traverse(expected)((requirement, status) => grade(state, requirement).map(result =>
        assertEquals(result.verdict, Some(status), clues(requirement, state)))).flatMap { _ =>
        penUp.resultFor(state, TestExecutionContext())
          .map(result => assertEquals(result.verdict, Some(Verdict.Correct), clues(state)))
      }
    }
  }

  test("unparsable source reports an error instead of passing absence requirements") {
    grade(ProgrammingStateTextBased.fromRaw("def ???", Python), NoLoops).map(result => assert(result.failure.nonEmpty))
  }

  test("structure and code counts judge only the code the entry reaches, in every language") {
    // `loop` is never called from the start; `side` calls `edge`, which the start reaches only through `side`.
    val python = ProgrammingStateTextBased.fromRaw(
      "from turtle import *\n\ndef loop():\n    for i in range(2):\n        pen_up()\n\ndef edge(n):\n    forward(n)\n\ndef side(n):\n    edge(n)\n    edge(n)\n\n" +
        "forward(5)\nside(10)", Python)
    val side = ProgramEntry.call("side", ProgramValue.Integer(3))
    def structure(requirement: ProgramStructureRequirement, entry: ProgramEntry) =
      ProgramStructureGrader(requirement, "structure", LanguageMapContentId("test/structure"), entry = entry)
    def forwards(maximum: Int, entry: ProgramEntry) =
      TurtleCommandUsageGrader(TurtleOperations.named("forward").map(TurtleOperations.name).get, maximum, CommandUsageMeasure.OccurrencesInCode, "forward", entry = entry)
    val expected = Seq(
      structure(NoLoops, ProgramEntry.start) -> Verdict.Correct,
      structure(DefinesFunction("edge", Seq("n")), ProgramEntry.start) -> Verdict.Correct,
      structure(DefinesFunction("loop"), ProgramEntry.start) -> Verdict.Incorrect,
      structure(DefinesFunction("edge", Seq("n")), side) -> Verdict.Correct,
      structure(DefinesFunction("edge", Seq("n")), ProgramEntry.call("loop")) -> Verdict.Incorrect,
      structure(UsesLoop, ProgramEntry.call("loop")) -> Verdict.Correct,
      structure(UsesLoop, ProgramEntry.call("missing")) -> Verdict.Incorrect,
      // From the start, `forward(5)` and `edge`'s one; from `side`, only `edge`'s.
      forwards(1, ProgramEntry.start) -> Verdict.Incorrect,
      forwards(2, ProgramEntry.start) -> Verdict.Correct,
      forwards(1, side) -> Verdict.Correct,
      forwards(0, side) -> Verdict.Incorrect)
    Future.traverse(Seq(python, python.toSnapStructured, python.toJavaState)) { state =>
      Future.traverse(expected)((grader, status) => grader.resultFor(state, TestExecutionContext()).map(result =>
        assertEquals(result.verdict, Some(status), clues(grader, state))))
    }
  }
}
