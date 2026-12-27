package it.evadid.workbook.interactions.programming.feedbackdemo.service

import it.evadid.vm.state.ProgramFixtures.pythonProgram

import it.evadid.core.datastructures.language.{AppLanguage, LanguageMap}
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.workbook.interactions.programming.feedbackdemo.config.BlockFeedbackConfig
import it.evadid.workbook.interactions.programming.feedbackdemo.model.{BlockFeedbackRequest, PythonRunStatus, PythonRuntimeOutcome, PythonTestResult}
import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.diagnostics.{CodeSmell, Diagnostic, Severity}
import it.evadid.workbook.interactions.programming.feedbackdemo.service.{BlockFeedbackFeedbackBuilder, BlockFeedbackTestPlan}
import it.evadid.workbook.interactions.programming.feedbackdemo.model.FeedbackStatus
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
    BlockFeedbackRequest(
      exerciseText = LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(
        AppLanguage.English -> "Return the maximum value in the list.",
        AppLanguage.German -> "Gib den größten Wert der Liste zurück."
      )),
      studentCodePython = pythonProgram(maximumSource).fullProgram,
      pythonSourceOverride = Some(maximumSource),
      submissionNr = 1,
      config = BlockFeedbackConfig(enableUnitTests = true),
      humanLanguage = language
    )

  private val plan = BlockFeedbackTestPlan(Nil, Nil, Nil)
  private val passedTest = PythonTestResult("maximum", true, "3", "3", None)
  private val success = PythonRuntimeOutcome(Seq(passedTest), Some(PythonRunStatus.Success), Some(1.0), None, None, None)
  private def finding(rule: CodeSmell, severity: Severity, text: String): Diagnostic =
    Diagnostic.codeSmell(rule, severity, MessageText.Untranslated(text))

  /** Core's texts in words; the findings here are untranslated. */
  private val words: MessageText => String = _.technical

  private val vmWarnings = Seq(
    finding(CodeSmell.UnusedVariable, Severity.Warning, "The following variables are never used: xs."),
    finding(CodeSmell.EmptyProgram, Severity.Error, "Unknown Python structure: xs[0]"),
    finding(CodeSmell.DeepNesting, Severity.Error, "value BeExpressionUnsupported(xs[0]) for assigning must be able to evaluate to BeDataTypeAtomic(MapBasedLanguageMap(...))!"),
    finding(CodeSmell.UnreachableCode, Severity.Warning, "Implicit Cast: it.evadid.vm.types.BeDataType$AnyType$@8de")
  )

  test("text Python does not display warnings from its incomplete block model") {
    val feedback = BlockFeedbackFeedbackBuilder.buildFeedback(request(), plan, success, Nil, vmWarnings, words)
    val hints = feedback.displayHints.mkString("\n")
    vmWarnings.foreach(warning => assert(!hints.contains(warning.text), hints))
    assert(!hints.contains("quick checks"), hints)
    assert(feedback.allTestsPassed)
  }

  test("text Python keeps its real source warnings") {
    val warning = finding(CodeSmell.InputCall, Severity.Warning, "Do not call input() inside this function.")
    val feedback = BlockFeedbackFeedbackBuilder.buildFeedback(request(), plan, success, Seq(warning), vmWarnings, words)
    assert(feedback.displayHints.exists(_.contains(warning.text)))
    assert(!feedback.displayHints.mkString("\n").contains("BeExpressionUnsupported"))
  }

  test("native block programs keep their block-model warnings") {
    val nativeRequest = request().copy(
      studentCodePython = pythonProgram("print(1)").fullProgram,
      pythonSourceOverride = None
    )
    val warning = vmWarnings.head
    val feedback = BlockFeedbackFeedbackBuilder.buildFeedback(nativeRequest, plan, success, Nil, Seq(warning), words)
    assert(feedback.displayHints.exists(_.contains(warning.text)))
  }

  test("failed maximum keeps the tutor explanation and numbered next steps") {
    val advice = "Your function currently returns the smallest value.\n\n1. Change the comparison from < to >.\n2. Try your code again with the supplied examples."
    val failed = success.copy(tests = Seq(passedTest.copy(passed = false, actual = "1")), normalizedScore = Some(0.0))
    val feedback = BlockFeedbackFeedbackBuilder.buildFeedback(
      request().copy(pythonSourceOverride = Some(maximumSource.replace("x > m", "x < m"))),
      plan.copy(derivedHints = Seq(advice)), failed, Nil, vmWarnings,
      words
    )
    assertEquals(feedback.displayHints, Seq(advice))
    assert(!feedback.allTestsPassed)
  }

  test("bullet suggestions remain separate numbered steps") {
    val advice = "Check your comparison.\n\n- Change < to >.\n- Run the examples again."
    val feedback = BlockFeedbackFeedbackBuilder.buildFeedback(request(), plan.copy(derivedHints = Seq(advice)), success, Nil, Nil, words)
    assertEquals(feedback.displayHints, Seq("Check your comparison.\n\n1. Change < to >.\n2. Run the examples again."))
  }

  Seq(
    AppLanguage.German -> "Gut gemacht! Du hast die Aufgabe gelöst.",
    AppLanguage.English -> "Nice work! You've solved the exercise."
  ).foreach { case (language, expected) =>
    test(s"successful feedback addresses the learner without claiming untested code quality: $language") {
      val feedback = BlockFeedbackFeedbackBuilder.buildFeedback(request(language), plan, success, Nil, Nil, words)
      assertEquals(feedback.displayHints, Seq(expected))
      assert(feedback.allTestsPassed)
      assertEquals(feedback.status, FeedbackStatus.FINISHED)
    }
  }

  test("cleanup notes read the code's tree: the unused imported name, with never called functions left out") {
    val source = "from math import floor, ceil\n\ndef unused():\n    return ceil(1)\n\n" +
      "def pairs(xs):\n    # pairs.append(x)\n    result = []\n    for x in xs:\n        for y in xs:\n            result.append((x, y))\n    return result\n\nprint(pairs([floor(1.5)]))\n"
    val script = request().copy(pythonSourceOverride = Some(source), config = BlockFeedbackConfig(enableUnitTests = true, isScriptExercise = true))
    val hint = BlockFeedbackFeedbackBuilder.buildFeedback(script, plan, success, Nil, Nil, words).displayHints.mkString("\n")
    assert(hint.contains("1. A small cleanup: Unused import on line 1: 'ceil'"), hint)
    assert(hint.contains("2. You could simplify nested loops with list comprehensions"), hint)
    val german = BlockFeedbackFeedbackBuilder.buildFeedback(script.copy(humanLanguage = AppLanguage.German), plan, success, Nil, Nil, words)
    assert(german.displayHints.mkString.contains("Nicht verwendeter Import in Zeile 1: 'ceil'"), german.displayHints.mkString)
  }

  test("passing test rows do not hide a runtime error") {
    val outcome = success.copy(runtimeError = Some("Execution stopped unexpectedly."))
    val feedback = BlockFeedbackFeedbackBuilder.buildFeedback(request(), plan, outcome, Nil, Nil, words)
    assert(!feedback.allTestsPassed)
    assertEquals(feedback.status, FeedbackStatus.IN_PROGRESS)
    assert(!feedback.displayHints.mkString("\n").contains("Nice work"))
  }

  test("a failed runtime cannot produce a success message from passing test rows") {
    val feedback = BlockFeedbackFeedbackBuilder.buildFeedback(request(), plan, success.copy(runStatus = Some(PythonRunStatus.RuntimeError)), Nil, Nil, words)
    assert(!feedback.allTestsPassed)
    assertEquals(feedback.status, FeedbackStatus.IN_PROGRESS)
    assert(!feedback.displayHints.mkString("\n").contains("Nice work"))
  }

  test("no executed tests cannot produce success") {
    val feedback = BlockFeedbackFeedbackBuilder.buildFeedback(request(), plan, success.copy(tests = Nil), Nil, Nil, words)
    assert(!feedback.allTestsPassed)
    assertEquals(feedback.status, FeedbackStatus.IN_PROGRESS)
    assert(!feedback.displayHints.mkString("\n").contains("Nice work"))
  }
