package it.evadid.workbook.interactions.programming

import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.vm.state.ProgramFixtures

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.vm.execution.{FunctionReference, ProgramValue}

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.code.defining.{BeDefineFunction, BeIntrinsic}
import it.evadid.workbook.abstractions.{ElementId, ExecutionContextInformation}
import it.evadid.workbook.abstractions.grading.Verdict

import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.CommandUsageMeasure
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.sync.UpdateImportance
import scala.concurrent.ExecutionContext.Implicits.global
import munit.FunSuite
import upickle.default.*
import it.evadid.vm.modules.SystemFunctionality
import scala.concurrent.Future
import it.evadid.vm.execution.{BeProgramInterpreter, ProgramEntry}

class CommandUsageGraderSpec extends FunSuite {
  private val state = ProgramFixtures.python(
    "from turtle import *\n\ndef step(n):\n    forward(n)\n    return n + 1\n\ndef unused():\n    step(10)\n\nfor i in range(3):\n    step(step(i))\n")
  private val step = state.toBeExpression.expression.subtree.collectFirst {
    case definition: BeDefineFunction if definition.signature.universalName == "step" => definition
  }.get.signature.reference

  test("the shared interpreter counts nested user calls without counting unused definitions or evaluating twice") {
    val execution = state.toBeExpression.startupRun
    assert(execution.completed, clues(execution.status))
    assertEquals(execution.executedCalls(step), 6)
    assertEquals(execution.executedCalls(TurtleOperations.reference("forward")), 6)
  }

  test("source and runtime maxima apply independently to user-defined functions") {
    val checks = Seq(
      // The call in `unused` does not count: the start never reaches it.
      (CommandUsageMeasure.OccurrencesInCode, 2, Verdict.Correct),
      (CommandUsageMeasure.OccurrencesInCode, 1, Verdict.Incorrect),
      (CommandUsageMeasure.CallsDuringExecution, 6, Verdict.Correct),
      (CommandUsageMeasure.CallsDuringExecution, 5, Verdict.Incorrect))
    Future.traverse(checks) { (measure, maximum, expected) =>
      val grader = CommandUsageGrader(step, maximum, measure, "steps")
      grader.resultFor(state, ExecutionContextInformation.default).map { result =>
        assertEquals(result.verdict, Some(expected))
      }
    }
  }

  test("typed limits are installed for every programming exercise and round-trip with the grader") {
    val limits = MaxCommandUsage(occurrencesInCode = Map(step -> 3), callsDuringExecution = Map(step -> 6))
    val exercise = ProgrammingExercise(ElementId("calls"), state, ProgrammingEditorConfig(maxCommandUsage = limits))
    assertEquals(exercise.gradingElements.count(_.isInstanceOf[CommandUsageGrader]), 2)
    assertEquals(read[MaxCommandUsage](write(limits)), limits)
    exercise.gradingElements.foreach { grader =>
      assertEquals(read[ProgrammingTestGrader](write[ProgrammingTestGrader](grader)), grader)
      assertEquals(readBinary[ProgrammingTestGrader](writeBinary[ProgrammingTestGrader](grader)), grader)
      assert(grader.key.startsWith("sha256:"))
    }
  }

  test("partial runs cannot satisfy execution limits") {
    val infinite = ProgramFixtures.python("def step(n):\n    return n\nwhile True:\n    step(1)\n")
    CommandUsageGrader(step, Int.MaxValue, CommandUsageMeasure.CallsDuringExecution, "infinite")
      .resultFor(infinite, ExecutionContextInformation.default).map { result =>
        assert(result.failure.nonEmpty)
      }
  }
  test("variadic console calls have one canonical identity and short-circuiting skips unevaluated calls") {
    val program = ProgramFixtures.python(
      "from turtle import *\n\ndef tick(n):\n    print(n)\n    return n\n\nprint(1, 2)\nif tick(0) and tick(1):\n    forward(9)\n")
    val execution = program.toBeExpression.startupRun
    assert(execution.completed, clues(execution.status))
    val print = SystemFunctionality.function(BeIntrinsic.Print, 3).reference
    assertEquals(execution.executedCalls(print), 2)
    val tick = program.toBeExpression.expression.subtree.collectFirst {
      case definition: BeDefineFunction if definition.signature.universalName == "tick" => definition.signature.reference
    }.get
    assertEquals(execution.executedCalls(tick), 1)
    assertEquals(execution.executedCalls.getOrElse(TurtleOperations.reference("forward"), 0), 0)
  }

  test("direct entry calls count the requested function once") {
    val execution = BeProgramInterpreter.run(state.toBeExpression.expression,
      ProgramEntry.Call(FunctionReference("step"), Seq(ProgramValue.Number(5))))
    assert(execution.completed, clues(execution.status))
    assertEquals(execution.executedCalls(step), 1)
    assertEquals(execution.executedCalls(TurtleOperations.reference("forward")), 1)
  }

  test("recursive calls retain one callable identity and count each invocation") {
    val recursive = ProgrammingState.fromRaw("def recurse(n):\n    if n > 0:\n        recurse(n - 1)\n\nrecurse(3)\n", Python)
    val reference = recursive.toBeExpression.expression.subtree.collectFirst {
      case definition: BeDefineFunction if definition.signature.universalName == "recurse" =>
        definition.signature.reference
    }.get
    val execution = recursive.toBeExpression.startupRun
    assert(execution.completed, clues(execution.status))
    assertEquals(execution.executedCalls(reference), 4)
  }

  test("inline console calls normalize variadic arity without merging different output operations") {
    import it.evadid.vm.code.defining.BeIntrinsic
    import it.evadid.vm.modules.SystemFunctionality
    val reference = SystemFunctionality.function(BeIntrinsic.PrintInline, 1).reference
    assertEquals(SystemFunctionality.function(BeIntrinsic.PrintInline, 3).reference, reference)
    assertNotEquals(SystemFunctionality.function(BeIntrinsic.Print, 1).reference, reference)
    assertNotEquals(SystemFunctionality.function(BeIntrinsic.PrintInlineErr, 1).reference, reference)
  }

}
