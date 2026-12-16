package it.evadid.homepage.ultrichdemo.service

import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.homepage.ultrichdemo.config.BlockFeedbackConfig
import it.evadid.homepage.ultrichdemo.model.{BlockFeedbackPythonTest, BlockFeedbackRequest, PythonRuntimeOutcome}
import it.evadid.homepage.ultrichdemo.runtime.{PythonRunRequest, PythonRunResult, PythonRunStatus, PythonTestResult, PythonTestStatus}
import it.evadid.vm.code.others.BeStartProgram
import munit.FunSuite

import scala.concurrent.{ExecutionContext, Future}

final class BlockFeedbackTestRunnerSpec extends FunSuite:

  private given ExecutionContext = ExecutionContext.Implicits.global

  private val visible = Seq(BlockFeedbackPythonTest("v1", "assert f() == 1", weight = 1.0),
    BlockFeedbackPythonTest("v2", "assert f() == 2", weight = 3.0))
  private val hidden = Seq(BlockFeedbackPythonTest("h1", "assert f() == 3", weight = 4.0))

  private def run(config: BlockFeedbackConfig, outcome: (String, Boolean) => (PythonTestStatus, Option[String]),
      runtimeError: Boolean => Option[String] = _ => None): Future[(PythonRuntimeOutcome, Int)] =
    val request = BlockFeedbackRequest(LanguageMap.universalMap("Task"), BeStartProgram(), Some("def f(): return 1"),
      submissionNr = 1, config = config)
    var calls = 0
    BlockFeedbackTestRunner.executeWithRuntime(request, BlockFeedbackTestFactory.deriveTestPlan(request), (req: PythonRunRequest, _) =>
      calls += 1
      val isHidden = req.hiddenTests.nonEmpty
      val tests = (req.visibleTests ++ req.hiddenTests).map { test =>
        val (status, message) = outcome(test.name, isHidden)
        PythonTestResult(test.name, status, isHidden, message, 0.0, test.hint)
      }
      val error = runtimeError(isHidden)
      Future.successful(PythonRunResult(if error.nonEmpty then PythonRunStatus.RuntimeError else PythonRunStatus.Success,
        tests, stdout = if isHidden then "hidden out" else "visible out", stderr = "", error = error, score = 0.0))
    ).map(_ -> calls)

  test("visible failures skip the hidden run and score only the visible weights") {
    run(BlockFeedbackConfig(visibleTests = visible, hiddenTests = hidden),
      (name, _) => if name == "v1" then (PythonTestStatus.Passed, None) else (PythonTestStatus.Failed, Some("expected= 2 actual= 1"))
    ).map { (outcome, calls) =>
      assertEquals(calls, 1)
      assertEquals(outcome.runStatus, Some(PythonRunStatus.Failed))
      assertEquals(outcome.normalizedScore, Some(0.25))
      assertEquals(outcome.tests.map(t => (t.name, t.passed, t.expected, t.actual)),
        Seq(("v1", true, "Test should pass", "OK"), ("v2", false, "2", "1")))
      assertEquals(outcome.stdout, Some("visible out"))
      assertEquals(outcome.stderr, None)
      assertEquals(outcome.runtimeError, None)
    }
  }

  test("passing visible tests add the hidden run, its weights and its output") {
    run(BlockFeedbackConfig(visibleTests = visible, hiddenTests = hidden),
      (name, _) => if name == "h1" then (PythonTestStatus.Errored, Some("boom")) else (PythonTestStatus.Passed, None)
    ).map { (outcome, calls) =>
      assertEquals(calls, 2)
      assertEquals(outcome.runStatus, Some(PythonRunStatus.Failed))
      assertEquals(outcome.normalizedScore, Some(0.5))
      assertEquals(outcome.tests.map(_.name), Seq("v1", "v2", "h1"))
      assertEquals(outcome.stdout, Some("visible out\nhidden out"))
    }
  }

  test("a runtime error in either run marks the outcome and keeps the first error") {
    run(BlockFeedbackConfig(visibleTests = visible, hiddenTests = hidden),
      (_, _) => (PythonTestStatus.Passed, None),
      hiddenRun => Option.when(hiddenRun)("hidden crashed")
    ).map { (outcome, _) =>
      assertEquals(outcome.runStatus, Some(PythonRunStatus.RuntimeError))
      assertEquals(outcome.runtimeError, Some("hidden crashed"))
      assertEquals(outcome.normalizedScore, Some(1.0))
    }
  }

  test("all visible tests passing without hidden tests is a success") {
    run(BlockFeedbackConfig(visibleTests = visible), (_, _) => (PythonTestStatus.Passed, None)).map { (outcome, calls) =>
      assertEquals(calls, 1)
      assertEquals(outcome.runStatus, Some(PythonRunStatus.Success))
      assertEquals(outcome.normalizedScore, Some(1.0))
    }
  }
