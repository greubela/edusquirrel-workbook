package it.evadid.workbook.interactions.programming.feedbackdemo.service

import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.workbook.interactions.programming.feedbackdemo.config.BlockFeedbackConfig
import it.evadid.workbook.interactions.programming.feedbackdemo.model.{BlockFeedbackPythonTest, BlockFeedbackRequest, PythonRunStatus, PythonRuntimeOutcome}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.execution.{ExecutionLimits, ExecutionOutcome, ProgramEntry, ProgramLog, ProgramLogEvent, ProgramLogKind, ProgramRunRecord, ProgramRunRequest}
import it.evadid.vm.execution.unittest.{AssertionComparison, BeTestResult, ComparisonOperator, ProgrammingTestRunner, TestFailure}
import munit.FunSuite

import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}

final class BlockFeedbackTestRunnerSpec extends FunSuite:

  private given ExecutionContext = ExecutionContext.Implicits.global

  private val visible = Seq(BlockFeedbackPythonTest("v1", "assert f() == 1"), BlockFeedbackPythonTest("v2", "assert f() == 2"))
  private val hidden = Seq(BlockFeedbackPythonTest("h1", "assert f() == 3"))

  private val passed = ProgrammingTestRunner.Result(BeTestResult.Passed)
  private val assertionFailed = ProgrammingTestRunner.Result(BeTestResult.Failed(TestFailure.Assertion),
    comparison = Some(AssertionComparison(ComparisonOperator.Lt, "2", "1", expectedLeft = true)))

  /** A run the program ended with `error`, after printing `printed`. */
  private def crashed(error: String, printed: String) = ProgrammingTestRunner.Result(
    BeTestResult.Failed(TestFailure.Program(ExecutionOutcome.Failed("The program raised an error."))),
    run = Some(ProgramRunRecord.Console(ProgramRunRequest(ProgramEntry.Startup(None), ExecutionLimits.unitTest), ExecutionOutcome.Failed(error),
      ProgramLog(Vector(ProgramLogEvent(Instant.EPOCH, ProgramLogKind.Output, printed))))))

  private def run(config: BlockFeedbackConfig, result: String => ProgrammingTestRunner.Result): Future[PythonRuntimeOutcome] =
    val request = BlockFeedbackRequest(LanguageMap.universalMap("Task"), BeStartProgram(), Some("def f(): return 1"),
      submissionNr = 1, config = config)
    BlockFeedbackTestRunner.executeWith(request, BlockFeedbackTestFactory.deriveTestPlan(request), test => Future.successful(result(test.name)))

  test("visible failures skip the hidden tests; a failed comparison shows its values; the score is the share passed") {
    run(BlockFeedbackConfig(visibleTests = visible, hiddenTests = hidden), name => if name == "v1" then passed else assertionFailed).map { outcome =>
      assertEquals(outcome.tests.map(t => (t.name, t.passed, t.expected, t.actual)),
        Seq(("v1", true, "Test should pass", "OK"), ("v2", false, "> 2", "1")))
      assertEquals(outcome.runStatus, Some(PythonRunStatus.Failed))
      assertEquals(outcome.normalizedScore, Some(0.5))
      assertEquals(outcome.runtimeError, None)
    }
  }

  test("a program error marks the outcome with the error and the output of its run") {
    run(BlockFeedbackConfig(visibleTests = visible, hiddenTests = hidden),
      name => if name == "h1" then crashed("NameError: name 'g' is not defined", "hello\n") else passed).map { outcome =>
      assertEquals(outcome.tests.map(_.name), Seq("v1", "v2", "h1"))
      assertEquals(outcome.runStatus, Some(PythonRunStatus.RuntimeError))
      assertEquals(outcome.runtimeError, Some("NameError: name 'g' is not defined"))
      assertEquals(outcome.stdout, Some("hello\n"))
      assert(outcome.tests.last.actual.contains("NameError"))
    }
  }

  test("all tests passing is a success") {
    run(BlockFeedbackConfig(visibleTests = visible, hiddenTests = hidden), _ => passed).map { outcome =>
      assertEquals(outcome.runStatus, Some(PythonRunStatus.Success))
      assertEquals(outcome.normalizedScore, Some(1.0))
    }
  }
