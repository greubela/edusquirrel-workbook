package it.evadid.workbook.interactions.programming.feedbackdemo.service

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.state.State
import it.evadid.workbook.interactions.gpt.LlmHintLoop
import it.evadid.workbook.interactions.gpt.chat.MessengerModel
import it.evadid.workbook.interactions.programming.feedbackdemo.ai.QualityViolation
import it.evadid.workbook.interactions.programming.feedbackdemo.model.{BlockFeedbackPythonTest, BlockFeedbackRequest, PythonRuntimeOutcome, PythonTestResult, TestEnding}
import it.evadid.vm.execution.unittest.{AssertionComparison, ComparisonOperator}
import munit.FunSuite

import scala.concurrent.Future
import scala.concurrent.ExecutionContext.Implicits.global

final class TutorFeedbackSpec extends FunSuite:
  private val source = "def max_in_list(xs):\n    m = xs[0]\n    for x in xs:\n        if x < m:\n            m = x\n    return m\n"
  private val test = BlockFeedbackPythonTest("unordered", "assert max_in_list([5, 1, 9, 2]) == 9")
  private val request = BlockFeedbackRequest("maxInList", "Implement `max_in_list(xs)` that returns the maximum value in a list.",
    source, AppLanguage.English, visibleTests = Seq(test))
  private val failed = PythonRuntimeOutcome(Seq(PythonTestResult("unordered",
    TestEnding.Mismatch(AssertionComparison(ComparisonOperator.Eq, "9", "1", expectedLeft = false)), "")))

  test("a failed test asks the LLM through the hint loop, rewriting with the quality gate's reasons, and shows its last answer") {
    val answer = "Your loop keeps the smaller value in the unordered case.\n1. Look at the comparison in the loop.\n2. Trace it for [5, 1, 9, 2]."
    val asked = State(Vector.empty[LlmHintLoop.Ask[String, QualityViolation]])
    def ask(question: LlmHintLoop.Ask[String, QualityViolation]): Future[LlmHintLoop.Outcome[String, QualityViolation]] =
      asked.update(_ :+ question)
      Future.successful(LlmHintLoop.Outcome(None, Seq(QualityViolation.Empty), MessengerModel.empty.addMessage(answer, MessengerModel.pAgent), 2))
    BlockFeedbackService.generateFeedback(request, failed, ask).map { tutor =>
      val question = asked.now().head
      assertEquals(question.maxRetries, 2)
      assert(question.retry(question.prompt, "x", Seq(QualityViolation.Empty)).contains(question.prompt), "a rewrite repeats the original task")
      assertEquals(tutor.aiHint, Some(answer))
      assertEquals(tutor.llmRewriteCount, 2)
      assert(tutor.feedback.displayHints.exists(_.contains("comparison")), tutor.feedback.displayHints)
    }
  }

  test("a failed LLM request falls back to the deterministic draft") {
    BlockFeedbackService.generateFeedback(request, failed, _ => Future.failed(IllegalStateException("offline"))).map { tutor =>
      assertEquals(tutor.aiHint, None)
      assert(tutor.feedback.displayHints.exists(_.trim.nonEmpty))
    }
  }

  test("passed tests ask no LLM") {
    val passed = PythonRuntimeOutcome(Seq(PythonTestResult("unordered", TestEnding.Passed, "")))
    BlockFeedbackService.generateFeedback(request.copy(pythonSource = source.replace("x < m", "x > m")), passed,
      _ => Future.failed(AssertionError("Unexpected LLM request"))).map { tutor =>
      assertEquals(tutor.aiHint, None)
      assert(tutor.feedback.allTestsPassed)
    }
  }
