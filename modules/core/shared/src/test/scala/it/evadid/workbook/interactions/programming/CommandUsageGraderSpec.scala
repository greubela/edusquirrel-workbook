package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.code.defining.{BeCallableReference, BeDefineFunction}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.workbook.abstractions.grading.GradingStatus

import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{CommandUsageMeasure}
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.workbook.sync.UpdateImportance
import scala.concurrent.ExecutionContext.Implicits.global
import munit.FunSuite
import upickle.default.*

class CommandUsageGraderSpec extends FunSuite {
  private val state = ProgrammingState.fromRaw(
    "def step(n):\n    forward(n)\n    return n + 1\n\ndef unused():\n    step(10)\n\nfor i in range(3):\n    step(step(i))\n",
    Python, KnownDependencies.libraries)
  private val step = BeCallableReference.of(state.toBeExpression.expression.subtree.collectFirst {
    case definition: BeDefineFunction if definition.functionTypeInfo.displayName.universalInterpretation() == "step" => definition
  }.get)

  test("the shared interpreter counts nested user calls without counting unused definitions or evaluating twice") {
    val execution = state.toBeExpression.programExecution
    assert(execution.completed, clues(execution.status))
    assertEquals(execution.executedCalls(step), 6)
    assertEquals(execution.executedCalls(BeCallableReference.turtle("forward")), 6)
  }

  test("source and runtime maxima apply independently to user-defined functions") {
    val checks = Seq(
      (CommandUsageMeasure.OccurrencesInCode, 3, GradingStatus.Correct),
      (CommandUsageMeasure.OccurrencesInCode, 2, GradingStatus.Incorrect),
      (CommandUsageMeasure.CallsDuringExecution, 6, GradingStatus.Correct),
      (CommandUsageMeasure.CallsDuringExecution, 5, GradingStatus.Incorrect))
    scala.concurrent.Future.traverse(checks) { (measure, maximum, expected) =>
      val grader = CommandUsageGrader(step, maximum, measure, "steps")
      grader.gradeStateSafe(state, true, UpdateImportance.MAJOR, ExecutionContextInformation.default).map { result =>
        assertEquals(result.gradingStatus, expected)
      }
    }
  }

  test("typed limits are installed for every programming exercise and round-trip with the grader") {
    val limits = MaxCommandUsage(occurrencesInCode = Map(step -> 3), callsDuringExecution = Map(step -> 6))
    val exercise = ProgrammingExercise("calls", state, ProgrammingEditorConfig(maxCommandUsage = limits))
    assertEquals(exercise.gradingElements.count(_.isInstanceOf[CommandUsageGrader]), 2)
    assertEquals(read[MaxCommandUsage](write(limits)), limits)
    exercise.gradingElements.foreach { grader =>
      assertEquals(read[ProgrammingTestGrader](write[ProgrammingTestGrader](grader)), grader)
      assertEquals(readBinary[ProgrammingTestGrader](writeBinary[ProgrammingTestGrader](grader)), grader)
      assert(grader.key.startsWith("sha256:"))
    }
  }

  test("partial runs cannot satisfy execution limits") {
    val infinite = ProgrammingState.fromRaw("def step(n):\n    return n\nwhile True:\n    step(1)\n", Python, KnownDependencies.libraries)
    CommandUsageGrader(step, Int.MaxValue, CommandUsageMeasure.CallsDuringExecution, "infinite")
      .gradeStateSafe(infinite, true, UpdateImportance.MAJOR, ExecutionContextInformation.default).map { result =>
        assert(result.gradingStatus.isError)
      }
  }
  test("variadic console calls have one canonical identity and short-circuiting skips unevaluated calls") {
    val program = ProgrammingState.fromRaw(
      "def tick(n):\n    print(n)\n    return n\n\nprint(1, 2)\nif tick(0) and tick(1):\n    forward(9)\n", Python, KnownDependencies.libraries)
    val execution = program.toBeExpression.programExecution
    assert(execution.completed, clues(execution.status))
    val print = BeCallableReference.of(it.evadid.vm.modules.SystemFunctionality.function(it.evadid.vm.code.defining.BeIntrinsic.Print, 3))
    assertEquals(execution.executedCalls(print), 2)
    val tick = program.toBeExpression.expression.subtree.collectFirst {
      case definition: BeDefineFunction if definition.functionTypeInfo.displayName.universalInterpretation() == "tick" => BeCallableReference.of(definition)
    }.get
    assertEquals(execution.executedCalls(tick), 1)
    assertEquals(execution.executedCalls.getOrElse(BeCallableReference.turtle("forward"), 0), 0)
  }

  test("direct entry calls count the requested function once") {
    val execution = it.evadid.vm.simulation.BeProgramInterpreter.run(state.toBeExpression.expression,
      it.evadid.vm.simulation.ProgramEntry.Call("step", Seq(it.evadid.vm.simulation.data.ProgramArgument.Number(5))))
    assert(execution.completed, clues(execution.status))
    assertEquals(execution.executedCalls(step), 1)
    assertEquals(execution.executedCalls(BeCallableReference.turtle("forward")), 1)
  }

  test("recursive calls retain one callable identity and count each invocation") {
    val recursive = ProgrammingState.fromRaw("def recurse(n):\n    if n > 0:\n        recurse(n - 1)\n\nrecurse(3)\n", Python)
    val reference = recursive.toBeExpression.expression.subtree.collectFirst {
      case definition: BeDefineFunction if definition.functionTypeInfo.displayName.universalInterpretation() == "recurse" =>
        BeCallableReference.of(definition)
    }.get
    val execution = recursive.toBeExpression.programExecution
    assert(execution.completed, clues(execution.status))
    assertEquals(execution.executedCalls(reference), 4)
  }

  test("inline console calls normalize variadic arity without merging different output operations") {
    import it.evadid.vm.code.defining.BeIntrinsic
    import it.evadid.vm.modules.SystemFunctionality
    val reference = BeCallableReference.of(SystemFunctionality.function(BeIntrinsic.PrintInline, 1))
    assertEquals(BeCallableReference.of(SystemFunctionality.function(BeIntrinsic.PrintInline, 3)), reference)
    assertNotEquals(BeCallableReference.of(SystemFunctionality.function(BeIntrinsic.Print, 1)), reference)
    assertNotEquals(BeCallableReference.of(SystemFunctionality.function(BeIntrinsic.PrintInlineErr, 1)), reference)
  }

}
