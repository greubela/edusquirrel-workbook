package it.evadid.workbook.interactions.programming.feedbackdemo.ai

import it.evadid.workbook.interactions.programming.feedbackdemo.ai.{PromptTemplates, QualityGate}
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.workbook.interactions.programming.feedbackdemo.diagnosis.{Diagnosis, DiagnosisCategory, TaskProfile}
import it.evadid.workbook.interactions.programming.feedbackdemo.decision.{BlockFeedbackSignals, DecisionLayer}
import it.evadid.workbook.interactions.programming.feedbackdemo.model.{PythonRuntimeOutcome, PythonTestResult, TestEnding}
import it.evadid.vm.execution.unittest.{AssertionComparison, ComparisonOperator}
import munit.FunSuite

final class QualityGateSpec extends FunSuite {

  // Minimal constraints for testing: all checks enabled, 2 steps required
  private val baseConstraints = PromptTemplates.OutputConstraints(
    maxWords = 90,
    requireMentionedTestName = false,
    forbidCodeBlocks = true,
    forbidProvidingFullSolution = true,
    forbidMarkdown = true,
    forbidBackticks = true,
    forbidChitchat = true,
    minSteps = 2,
    maxSteps = 2,
    isGerman = true
  )

  private val simpleSource =
    """def max_in_list(xs):
      |    result = 0
      |    for x in xs:
      |        if x > result:
      |            result = x
      |            return result""".stripMargin

  private def assertStructureHint(text: String, german: Boolean, expected: Boolean, message: String,
      source: String = simpleSource): Unit = {
    val result = QualityGate.enforce(text, baseConstraints.copy(isGerman = german), Seq.empty, source)
    assertEquals(result.violations.contains(QualityViolation.UnsupportedStructureHint), expected,
      s"$message Violations: ${result.violations}")
  }

  test("words that only contain a structure's name do not count as structure advice") {
    List(
      ("'Versetze' should NOT trigger unsupported_structure_hint",
        """Deine Funktion gibt aktuell nur das Maximum des ersten Elements zurück.
          |1. Versetze die Rückgabe-Anweisung aus der Schleife.
          |2. Stelle sicher, dass der Anfangswert korrekt ist.""".stripMargin, true,
        "'Versetze' falsely triggered unsupported_structure_hint."),
      ("'Setze' should NOT trigger unsupported_structure_hint",
        """Dein Code bricht zu früh ab.
          |1. Setze den Anfangswert von result korrekt.
          |2. Verschiebe die Rückgabe nach der Schleife.""".stripMargin, true,
        "'Setze' falsely triggered unsupported_structure_hint."),
      ("'ersetze' should NOT trigger unsupported_structure_hint",
        """Dein Code gibt einen falschen Wert zurück.
          |1. Ersetze den Startwert durch einen passenden Wert.
          |2. Verschiebe return aus der Schleife heraus.""".stripMargin, true,
        "'ersetze' falsely triggered unsupported_structure_hint."),
      ("'offset' should NOT trigger unsupported_structure_hint",
        """Your function returns an offset value instead of the maximum.
          |1. Move the return statement outside the loop.
          |2. Initialize result with a proper starting value.""".stripMargin, false,
        "'offset' falsely triggered unsupported_structure_hint."),
      ("'reset' should NOT trigger unsupported_structure_hint",
        """Your loop seems to reset in each iteration.
          |1. Move the return statement after the loop ends.
          |2. Set the initial value of result appropriately.""".stripMargin, false,
        "'reset'/'Set the value' falsely triggered unsupported_structure_hint."),
      ("'predict' should NOT trigger unsupported_structure_hint",
        """Try to predict what your function returns for a small input.
          |1. Trace through each iteration step by step.
          |2. Move the return so it runs after the loop.""".stripMargin, false,
        "'predict' falsely triggered unsupported_structure_hint.")
    ).foreach { (_, text, german, message) => assertStructureHint(text, german, expected = false, message = message) }
  }

  test("advice to use a set, dict, dictionary or hashmap is flagged when the code has none") {
    List(
      ("'a set' advice SHOULD trigger unsupported_structure_hint when no set in source",
        """Verwende ein Set, um doppelte Einträge zu entfernen.
          |1. Erstelle ein Set aus der Liste.
          |2. Gib das Maximum des Sets zurück.""".stripMargin, true,
        "Data-structure 'set' advice should trigger."),
      ("'use a set' in English SHOULD trigger unsupported_structure_hint",
        """You should use a set to remove duplicates.
          |1. Convert the list to a set first.
          |2. Then find the maximum value.""".stripMargin, false,
        "English 'use a set' should trigger."),
      ("standalone 'dict' advice SHOULD trigger unsupported_structure_hint when no dict in source",
        """Nutze ein dict, um die Werte zu speichern.
          |1. Erstelle ein dict für die Zuordnung.
          |2. Gib den maximalen Wert zurück.""".stripMargin, true,
        "Standalone 'dict' advice should trigger."),
      ("'dictionary' SHOULD trigger unsupported_structure_hint",
        """Verwende ein Dictionary, um die Werte zu speichern.
          |1. Erstelle ein Dictionary für die Zuordnung.
          |2. Gib den maximalen Wert zurück.""".stripMargin, true,
        "'dictionary' advice should trigger."),
      ("'hashmap' SHOULD trigger unsupported_structure_hint",
        """Consider using a hashmap to store the values.
          |1. Create a hashmap mapping elements to counts.
          |2. Return the element with the highest count.""".stripMargin, false,
        "'hashmap' advice should trigger.")
    ).foreach { (_, text, german, message) => assertStructureHint(text, german, expected = true, message = message) }
  }

  test("structure advice is checked against the code's tree: set() is a set, f-string braces build no dict, loops in turn are not nested") {
    val sourceWithSet =
      """def unique_max(xs):
        |    s = set(xs)
        |    return max(s)""".stripMargin
    assertStructureHint(
      """Du verwendest ein Set korrekt, aber die Logik stimmt nicht.
        |1. Überprüfe, was set() mit deiner Liste macht.
        |2. Stelle sicher, dass du das Maximum korrekt zurückgibst.""".stripMargin,
      german = true, expected = false, message = "Set advice should be allowed when source uses set().", source = sourceWithSet)
    val dictAdvice = "Use a dict to store the values.\n1. Create a dict for the mapping.\n2. Return the largest value."
    assertStructureHint(dictAdvice, german = false, expected = true, message = "f-string braces are no dict.",
      source = "def show(x):\n    return f\"{x}\"")
    assertStructureHint(dictAdvice, german = false, expected = false, message = "A dict display is a dict.",
      source = "def show(x):\n    return {x: 1}")
    val loopAdvice = "Your nested loops repeat work.\n1. Move the inner loop out.\n2. Compare once per element."
    val inTurn = "def f(xs):\n    for x in xs:\n        print(x)\nfor y in [1]:\n    f([y])"
    assertStructureHint(loopAdvice, german = false, expected = true, message = "Loops in turn are not nested.", source = inTurn)
    val nested = "def f(xs):\n    for x in xs:\n        while x > 0:\n            x -= 1"
    assertStructureHint(loopAdvice, german = false, expected = false, message = "A loop in a loop is nested.", source = nested)
  }

  /** The gate's result for `text` with at least `minSteps` and at most `maxSteps` steps of at most `maxWords` words. */
  private def gated(text: String, minSteps: Int = 1, maxSteps: Int = 2, maxWords: Int = 90) =
    QualityGate.enforce(text, baseConstraints.copy(minSteps = minSteps, maxSteps = maxSteps, maxWords = maxWords), Nil)

  test("one correction is kept as it is, none asks for a rewrite, and passing feedback needs none") {
    val one = "Your comparison selects the smaller value.\n1. Change the comparison direction."
    val none = "Your comparison selects the smaller value."
    val passing = "Nicely done, your solution gives the expected results for these examples."
    for (text, minSteps, passes) <- List((one, 1, true), (none, 1, false), (passing, 0, true)) do {
      val result = gated(text, minSteps = minSteps, maxSteps = 4)
      assertEquals(result.passed, passes, result.violations.mkString(", "))
      assertEquals(result.finalText, text)
    }
    assertEquals(gated(none).violations, Seq(QualityViolation.TooFewSteps(0, 1)))
  }

  test("steps are renumbered, wrapped steps joined, numbers inside sentences are no steps, and shortening keeps whole sentences and steps") {
    List(
      gated("Check the updates.\n4) Adjust the initial value.\n8. Move the return.\n* Keep the update inside the loop.\n• Use the updated result.", maxSteps = 4) ->
        "Check the updates.\n1. Adjust the initial value.\n2. Move the return.\n3. Keep the update inside the loop.\n4. Use the updated result.",
      gated("Your function returns too early.\n1. Move the return statement\n   after the loop finishes.\n2. Keep updating the result\n   inside the loop.", minSteps = 2) ->
        "Your function returns too early.\n1. Move the return statement after the loop finishes.\n2. Keep updating the result inside the loop.",
      gated("3.14 is the current result.\n-5 is the required result.\n1) Correct the calculation.") ->
        "3.14 is the current result. -5 is the required result.\n1. Correct the calculation.",
      gated("Your function updates the result when it finds a smaller value.\nThat is why the largest value is lost.\n1. Change the comparison direction.", maxWords = 12) ->
        "Your function updates the result when it finds a smaller value. That is why the largest value is lost.\n1. Change the comparison direction.",
      gated("Start with these corrections.\n1. Keep this correction.\n   Keep its explanation.\n2. Drop this correction.\n   Drop its explanation.", maxSteps = 1) ->
        "Start with these corrections.\n1. Keep this correction. Keep its explanation."
    ).foreach((result, expected) => assertEquals(result.finalText, expected))
  }

  test("failure prompts require one numbered correction in both languages, success requires none") {
    for
      language <- Seq(AppLanguage.English, AppLanguage.German)
      passed <- Seq(false, true)
    do
      val tests = Seq("positive", "mixed", "negative").map(name =>
        PythonTestResult(name,
          if passed then TestEnding.Passed else TestEnding.Mismatch(AssertionComparison(ComparisonOperator.Eq, "9", "1", expectedLeft = false)), ""))
      val signals = BlockFeedbackSignals(
        rawPython = simpleSource, pythonRules = Nil,
        runtimeOutcome = PythonRuntimeOutcome(tests),
        linesOfCode = 6, nonEmptyLineCount = 6, commentLineCount = 0, blankLineCount = 0,
        printCount = 0)
      val decision = DecisionLayer.route(signals)
      val diagnosis = Diagnosis(DiagnosisCategory.Logic, decision.primaryIssue, Nil,
        decision.severity, decision.confidence, Nil, Nil, TaskProfile.Empty, Nil)
      val prompt = PromptTemplates.buildPrompt(signals, diagnosis, decision, language,
        tests.map(_.name), "Return the maximum value in the list.", simpleSource)
      assertEquals(prompt.constraints.minSteps, if passed then 0 else 1)
      assertEquals(prompt.constraints.maxSteps, if passed then 2 else 4)
      val evidenceRule = if language == AppLanguage.German then "Erfinde keine zusätzlichen Anforderungen" else "Do not invent extra requirements"
      assert(prompt.prompt.contains(evidenceRule))
      if !passed then assert(prompt.prompt.contains("(1., 2., ...)"))
  }
}
