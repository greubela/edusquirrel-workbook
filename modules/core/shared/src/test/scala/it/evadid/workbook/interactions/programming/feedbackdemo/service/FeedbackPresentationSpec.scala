package it.evadid.workbook.interactions.programming.feedbackdemo.service

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.workbook.interactions.programming.feedbackdemo.model.{BlockFeedbackRequest, PythonRunStatus, PythonRuntimeOutcome, PythonTestResult}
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
  private val passedTest = PythonTestResult("maximum", true, "3", "3", None)
  private val success = PythonRuntimeOutcome(Seq(passedTest), Some(PythonRunStatus.Success), Some(1.0), None, None, None)
  test("failed maximum keeps the tutor explanation and numbered next steps") {
    val advice = "Your function currently returns the smallest value.\n\n1. Change the comparison from < to >.\n2. Try your code again with the supplied examples."
    val failed = success.copy(tests = Seq(passedTest.copy(passed = false, actual = "1")), normalizedScore = Some(0.0))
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

  test("cleanup notes read the code's tree: the unused imported name, with never called functions left out") {
    val source = "from math import floor, ceil\n\ndef unused():\n    return ceil(1)\n\n" +
      "def pairs(xs):\n    # pairs.append(x)\n    result = []\n    for x in xs:\n        for y in xs:\n            result.append((x, y))\n    return result\n\nprint(pairs([floor(1.5)]))\n"
    val script = request().copy(pythonSource = source, isScriptExercise = true)
    val hint = BlockFeedbackFeedbackBuilder.buildFeedback(script, plan, success).displayHints.mkString("\n")
    assert(hint.contains("1. A small cleanup: Unused import on line 1: 'ceil'"), hint)
    assert(hint.contains("2. You could simplify nested loops with list comprehensions"), hint)
    val german = BlockFeedbackFeedbackBuilder.buildFeedback(script.copy(humanLanguage = AppLanguage.German), plan, success)
    assert(german.displayHints.mkString.contains("Nicht verwendeter Import in Zeile 1: 'ceil'"), german.displayHints.mkString)
  }

  test("passing test rows do not hide a runtime error") {
    val outcome = success.copy(runtimeError = Some("Execution stopped unexpectedly."))
    val feedback = BlockFeedbackFeedbackBuilder.buildFeedback(request(), plan, outcome)
    assert(!feedback.allTestsPassed)
    assert(!feedback.displayHints.mkString("\n").contains("Nice work"))
  }

  test("a failed runtime cannot produce a success message from passing test rows") {
    val feedback = BlockFeedbackFeedbackBuilder.buildFeedback(request(), plan, success.copy(runStatus = Some(PythonRunStatus.RuntimeError)))
    assert(!feedback.allTestsPassed)
    assert(!feedback.displayHints.mkString("\n").contains("Nice work"))
  }

  test("no executed tests cannot produce success") {
    val feedback = BlockFeedbackFeedbackBuilder.buildFeedback(request(), plan, success.copy(tests = Nil))
    assert(!feedback.allTestsPassed)
    assert(!feedback.displayHints.mkString("\n").contains("Nice work"))
  }
