package it.evadid.workbook.interactions.programming.feedbackdemo.service

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.workbook.interactions.programming.feedbackdemo.model.{BlockFeedbackRequest, PythonRuntimeOutcome, PythonTestResult, TestEnding}
import munit.FunSuite

final class FeedbackPresentationSpec extends FunSuite:
  private val maximumSource =
    """def maximum(xs):
      |    m = xs[0]
      |    for x in xs:
      |        if x > m:
      |            m = x
      |    return m
      |""".stripMargin

  private def request(language: HumanLanguage = AppLanguage.English): BlockFeedbackRequest =
    BlockFeedbackRequest("maximum", "Return the maximum value in the list.", maximumSource, language)

  private val plan = BlockFeedbackTestPlan(Nil, Nil, Nil)
  private val passedTest = PythonTestResult("maximum", TestEnding.Passed, "")
  private val success = PythonRuntimeOutcome(Seq(passedTest))
  test("failed maximum keeps the tutor explanation and numbered next steps") {
    val advice = "Your function currently returns the smallest value.\n\n1. Change the comparison from < to >.\n2. Try your code again with the supplied examples."
    val failed = PythonRuntimeOutcome(Seq(passedTest.copy(ending = TestEnding.Failed)))
    val feedback = BlockFeedbackFeedbackBuilder.buildFeedback(
      request().copy(pythonSource = maximumSource.replace("x > m", "x < m")), plan.copy(derivedHints = Seq(advice)), failed)
    assertEquals(feedback.displayHints, Seq(advice))
    assert(!feedback.allTestsPassed)
  }

  test("bullet suggestions remain separate numbered steps") {
    val advice = "Check your comparison.\n\n- Change < to >.\n- Run the examples again."
    val feedback = BlockFeedbackFeedbackBuilder.buildFeedback(request(), plan.copy(derivedHints = Seq(advice)), success)
    assertEquals(feedback.displayHints, Seq("Check your comparison.\n\n1. Change < to >.\n2. Run the examples again."))
  }

  Seq(
    AppLanguage.German -> "Gut gemacht! Du hast die Aufgabe gelöst.",
    AppLanguage.English -> "Nice work! You've solved the exercise."
  ).foreach { case (language, expected) =>
    test(s"successful feedback addresses the learner without claiming untested code quality: $language") {
      val feedback = BlockFeedbackFeedbackBuilder.buildFeedback(request(language), plan, success)
      assertEquals(feedback.displayHints, Seq(expected))
      assert(feedback.allTestsPassed)
    }
  }

  test("cleanup notes read the code's tree, with never called functions left out, and leave the static rules' findings to the editor") {
    val source = "from math import floor, ceil\n\ndef unused():\n    return ceil(1)\n\n" +
      "def pairs(xs):\n    # pairs.append(x)\n    result = []\n    for x in xs:\n        for y in xs:\n            result.append((x, y))\n    return result\n\nprint(pairs([floor(1.5)]))\n"
    val script = request().copy(pythonSource = source, isScriptExercise = true)
    val hint = BlockFeedbackFeedbackBuilder.buildFeedback(script, plan, success).displayHints.mkString("\n")
    assert(hint.contains("1. A small cleanup: The following function is defined but never called"), hint)
    assert(hint.contains("2. You could simplify nested loops with list comprehensions"), hint)
    assert(!hint.contains("import"), "the unused import is the static rules' finding, marked in the editor")
  }

  test("a runtime error is a failed test, so it cannot produce a success message") {
    val crashed = success.copy(tests = Seq(passedTest, PythonTestResult("other", TestEnding.Crashed("ValueError: bad"), "")))
    val feedback = BlockFeedbackFeedbackBuilder.buildFeedback(request(), plan, crashed)
    assert(!feedback.allTestsPassed)
    assertEquals(crashed.runtimeError, Some("ValueError: bad"))
    assert(!feedback.displayHints.mkString("\n").contains("Nice work"))
  }

  test("no executed tests cannot produce success") {
    val feedback = BlockFeedbackFeedbackBuilder.buildFeedback(request(), plan, success.copy(tests = Nil))
    assert(!feedback.allTestsPassed)
    assert(!feedback.displayHints.mkString("\n").contains("Nice work"))
  }
