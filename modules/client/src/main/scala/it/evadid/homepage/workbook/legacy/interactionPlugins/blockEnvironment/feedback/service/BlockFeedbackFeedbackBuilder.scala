package it.evadid.homepage.workbook.legacy.interactionPlugins.blockEnvironment.feedback.service

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.homepage.workbook.legacy.interactionPlugins.blockEnvironment.feedback.BlockFeedbackTestResultFormatter
import it.evadid.homepage.workbook.legacy.interactionPlugins.blockEnvironment.feedback.model.{BlockFeedbackRequest, FeedbackTestDisplay, PythonRuntimeOutcome, PythonTestResult, BlockFeedbackResult}
import it.evadid.vm.analysis.feedback.{PythonSourceFacts, RuleResult, RuleSeverity}
import it.evadid.homepage.workbook.legacy.interactionPlugins.blockEnvironment.feedback.runtime.PythonRunStatus
import it.evadid.homepage.workbook.legacy.model.feedback.FeedbackStatus

/**
 * Builds the final UI feedback from runtime outcomes and the derived test plan.
 */
object BlockFeedbackFeedbackBuilder:

  private def sanitizeStudentMessage(text: String): String =
    val normalized =
      Option(text)
      .getOrElse("")
      .replace("–", " ")
      .replace("—", " ")
      .replace("--", " ")
    val numbered =
      normalized
        .split("\n", -1)
        .toSeq
        .foldLeft((Vector.empty[String], 1)) { case ((acc, idx), line) =>
          val t = line.trim
          if t.startsWith("• ") || t.startsWith("- ") || t.startsWith("* ") then
            (acc :+ s"$idx. ${t.drop(2).trim}", idx + 1)
          else
            (acc :+ t, idx)
        }
        ._1
        .mkString("\n")

    numbered
      .replaceAll("[ \\t]{2,}", " ")
      .trim

  private def looksSmallBounded(exerciseText: String): Boolean =
    val text = Option(exerciseText).getOrElse("").trim
    if text.isEmpty then false
    else
      // Heuristic: if the statement mentions an explicit numeric range with a small upper bound,
      // performance warnings are usually confusing.
      val rangeRe = "(?s).*?(\\d{1,6})\\s*\\.\\.\\s*(\\d{1,6}).*".r
      val leRe = "(?s).*?(<=|≤)\\s*(\\d{1,6}).*".r
      val maxRe = "(?is).*?\\b(max|maximum|at most|höchstens|maximal)\\b[^\\d]{0,20}(\\d{1,6}).*".r

      def smallUpperBound(n: Int): Boolean = n > 0 && n <= 10000

      text match
        case rangeRe(_, hi) => hi.toIntOption.exists(smallUpperBound)
        case leRe(_, hi)    => hi.toIntOption.exists(smallUpperBound)
        case maxRe(_, hi)   => hi.toIntOption.exists(smallUpperBound)
        case _              => false

  private def isRedundantTestMessage(msg: String): Boolean =
    val lower = msg.trim.toLowerCase
    lower == "assertion failed" || lower.startsWith("assertion failed")

  private def detectDeadCodeIssues(facts: PythonSourceFacts, humanLanguage: HumanLanguage): Seq[String] =
    val isGerman = humanLanguage == AppLanguage.German
    facts.unusedImports.map(imported =>
      if isGerman then s"Nicht verwendeter Import in Zeile ${imported.line}: '${imported.name}'"
      else s"Unused import on line ${imported.line}: '${imported.name}'"
    ) ++ facts.underscoreVariables.map(variable =>
      if isGerman then s"Nicht verwendete Variable in Zeile ${variable.line} (beginnt mit _)"
      else s"Unused variable on line ${variable.line} (starts with _)"
    )

  private def analyzePerfOptimizations(facts: PythonSourceFacts, humanLanguage: HumanLanguage): Seq[String] =
    val isGerman = humanLanguage == AppLanguage.German
    val comprehensions = Option.when(facts.appendingNestedFor && !facts.listComprehensions)(
      if isGerman then "Du könntest verschachtelte Schleifen mit List Comprehensions vereinfachen"
      else "You could simplify nested loops with list comprehensions")
    val depth = facts.loopDepth
    val nesting = Option.when(depth >= 3)(
      if isGerman then s"Dein Code hat $depth verschachtelte Schleifen-Ebenen. Tiefe Schachtelung kann schwer lesbar und ineffizient sein überlege, ob du die Logik vereinfachen kannst."
      else s"Your code has $depth levels of nested loops. Deep nesting can be hard to read and inefficient consider whether the logic can be simplified.")
    comprehensions.toSeq ++ nesting

  private def analyzeCodeStyle(facts: PythonSourceFacts, humanLanguage: HumanLanguage): Seq[String] =
    val printCount = facts.printCalls
    val isGerman = humanLanguage == AppLanguage.German
    if printCount > 5 then
      Seq(if isGerman then "Du hast viele Debug Print Anweisungen. Überlege, welche wirklich nötig sind"
        else "You have many debug print statements. Consider which ones are really necessary")
    else if printCount > 2 then
      Seq(if isGerman then "Du hast noch Debug Print Anweisungen, die du vor dem Einreichen entfernen könntest"
        else "You still have debug print statements that you could remove before submitting")
    else Seq.empty

  def buildFeedback(
    request: BlockFeedbackRequest,
    plan: BlockFeedbackTestPlan,
    outcome: PythonRuntimeOutcome,
    pythonRules: Seq[RuleResult],
    vmRules: Seq[RuleResult]
  ): BlockFeedbackResult =
    val rawPython = request.pythonSource
    val hints0 =
      collectGeneralHints(
        rawPython = rawPython,
        tests = outcome.tests,
        runtimeError = outcome.runtimeError,
        planHints = plan.derivedHints,
        pythonRules = pythonRules,
        vmRules = if request.pythonSourceOverride.isDefined then Seq.empty else vmRules,
        humanLanguage = request.humanLanguage
      )
    val (normalizedScore, status) =
      computeScoreAndStatus(
        rawPython,
        outcome.tests,
        outcome.normalizedScore,
        if outcome.runtimeError.nonEmpty then Some(PythonRunStatus.RuntimeError) else outcome.runStatus,
        request.config.enableUnitTests
      )
    val summary = sanitizeStudentMessage(buildSummary(outcome.tests, normalizedScore, request.humanLanguage))

    val allTestsPassed = request.config.enableUnitTests && outcome.tests.nonEmpty && outcome.tests.forall(_.passed) &&
      outcome.runStatus.contains(PythonRunStatus.Success) && outcome.runtimeError.isEmpty
    // "Orphaned" functions, irrelevant to the exercise: a student pastes in `def merge_sorted(...)` when working on a
    // Fibonacci exercise and never calls it.
    val orphanedDefs =
      if request.config.isScriptExercise then PythonSourceFacts.of(rawPython).unusedFunctions.map(_.name) else Seq.empty
    val hintsRaw =
      if hints0.nonEmpty then hints0
      else if allTestsPassed then
        // Analysis leaves the orphaned functions out, so it does not fire on irrelevant code.
        val relevant = PythonSourceFacts.of(rawPython, without = orphanedDefs.toSet)
        val deadCodeIssues = detectDeadCodeIssues(relevant, request.humanLanguage)
        val perfSuggestions = analyzePerfOptimizations(relevant, request.humanLanguage)
        val styleSuggestions = analyzeCodeStyle(relevant, request.humanLanguage)
        val isGerman = request.humanLanguage == AppLanguage.German
        val orphanHints: Seq[String] = if orphanedDefs.nonEmpty then
          val names = orphanedDefs.mkString(", ")
          val single = orphanedDefs.size == 1
          if isGerman then
            if single then Seq(s"Folgende Funktion ist definiert, wird aber nirgends aufgerufen und hat nichts mit dieser Aufgabe zu tun: $names. Du kannst sie entfernen.")
            else Seq(s"Folgende Funktionen sind definiert, werden aber nirgends aufgerufen und haben nichts mit dieser Aufgabe zu tun: $names. Du kannst sie entfernen.")
          else
            if single then Seq(s"The following function is defined but never called and is unrelated to this exercise: $names. You can remove it.")
            else Seq(s"The following functions are defined but never called and are unrelated to this exercise: $names. You can remove them.")
        else Seq.empty

        Seq(buildIntelligentPassFeedback(
          humanLanguage = request.humanLanguage,
          rawPython = rawPython,
          isScriptExercise = request.config.isScriptExercise,
          deadCodeIssues = deadCodeIssues ++ orphanHints,
          perfSuggestions = perfSuggestions,
          styleSuggestions = styleSuggestions
        ))
      else hints0

    val hints = hintsRaw.map(sanitizeStudentMessage).filter(_.nonEmpty)

    val displayHints = if hints.nonEmpty then hints else Seq(summary)
    val testDefMap = (plan.visibleTests ++ plan.hiddenTests).map(t => t.name -> t).toMap
    val visibleTestNames = plan.visibleTests.map(_.name).toSet
    val isGermanForDisplay = request.humanLanguage == AppLanguage.German
    val displayTests = outcome.tests.map { test =>
      val runtimeMsg = test.message.filter(_.trim.nonEmpty).getOrElse("")
      val isHidden = !visibleTestNames.contains(test.name)
      val msg =
        if runtimeMsg.nonEmpty then runtimeMsg
        else if !test.passed || isHidden then
          testDefMap.get(test.name)
            .flatMap(td => if isGermanForDisplay then td.hintDE else td.hint)
            .getOrElse("")
        else ""
      val expectedActual =
        if isHidden then None
        else
          BlockFeedbackTestResultFormatter.expectedActual(
            test = test,
            humanLanguage = request.humanLanguage,
            onlyWhenFailed = true
          )
      FeedbackTestDisplay(
        name = test.name,
        passed = test.passed,
        message = msg,
        expectedActual = expectedActual
      )
    }

    BlockFeedbackResult(
      summary = summary,
      tests = outcome.tests,
      generalHints = hints,
      displayHints = displayHints,
      displayTests = displayTests,
      allTestsPassed = allTestsPassed,
      rawPython = rawPython,
      status = status,
      normalizedScore = normalizedScore
    )

  private def buildIntelligentPassFeedback(
    humanLanguage: HumanLanguage,
    rawPython: String,
    isScriptExercise: Boolean,
    deadCodeIssues: Seq[String],
    perfSuggestions: Seq[String],
    styleSuggestions: Seq[String]
  ): String =
    val isGerman = humanLanguage == AppLanguage.German
    val baseline =
      if isGerman then "Gut gemacht! Du hast die Aufgabe gelöst."
      else "Nice work! You've solved the exercise."
    val allIssues = deadCodeIssues ++ perfSuggestions ++ styleSuggestions
    if allIssues.isEmpty then baseline
    else
      val improvements =
        deadCodeIssues.headOption.map(issue => if isGerman then s"Eine kleine Aufräumaktion: $issue" else s"A small cleanup: $issue").toSeq ++
          styleSuggestions.headOption ++ perfSuggestions.headOption
      val improvementText =
        if improvements.size == 1 then
          if isGerman then "\n\nEine kleine Anmerkung: " + improvements.head
          else "\n\nOne small note: " + improvements.head
        else if improvements.size >= 2 then
          val numbered = improvements.take(2).zipWithIndex.map { case (msg, idx) => s"${idx + 1}. $msg" }.mkString("\n")
          if isGerman then "\n\nKleine Verbesserungen:\n" + numbered
          else "\n\nSmall improvements:\n" + numbered
        else ""
      baseline + improvementText

  private def collectGeneralHints(
    rawPython: String,
    tests: Seq[PythonTestResult],
    runtimeError: Option[String],
    planHints: Seq[String],
    pythonRules: Seq[RuleResult],
    vmRules: Seq[RuleResult],
    humanLanguage: HumanLanguage
  ): Seq[String] =
    val runtimeHints =
      runtimeError.toSeq ++
        tests
          .filterNot(_.passed)
          .flatMap(_.message)
          .filterNot(isRedundantTestMessage)
    val ruleHints = formatRuleHints(pythonRules) ++ formatRuleHints(vmRules)

    val distinctPlanHints = planHints.map(_.trim).filter(_.nonEmpty).distinct
    val distinctRuleHints = ruleHints.map(_.trim).filter(_.nonEmpty).distinct
    val distinctRuntimeHints = runtimeHints.map(_.trim).filter(_.nonEmpty).distinct

    if rawPython.trim.isEmpty then
      distinctPlanHints
    else if distinctPlanHints.nonEmpty then
      Seq(buildTutorMessage(distinctPlanHints, distinctRuleHints, distinctRuntimeHints, humanLanguage))
    else
      (distinctRuleHints ++ distinctRuntimeHints).distinct

  private def buildTutorMessage(
    planHints: Seq[String],
    ruleHints: Seq[String],
    runtimeHints: Seq[String],
    humanLanguage: HumanLanguage
  ): String =
    val isGerman = humanLanguage == AppLanguage.German
    val base = planHints.mkString("\n\n").trim

    val extras =
      Seq(
        if ruleHints.nonEmpty then
          val intro = if isGerman then "Zus\u00E4tzlich (kurze Checks):" else "Also (quick checks):"
          Some(intro + "\n" + ruleHints.map(h => s"- $h").mkString("\n"))
        else None,
        None
      ).flatten

    if extras.nonEmpty then (base + "\n\n" + extras.mkString("\n\n")).trim
    else base

  private def formatRuleHints(results: Seq[RuleResult]): Seq[String] =
    def sanitizeRuleMessage(msg: String): String =
      Option(msg)
        .getOrElse("")
        .replaceAll("(^|\\n)\\s*(?:PY|VM)_[A-Z0-9_]+\\s*:\\s*", "$1")
        .replaceAll("\\b(?:PY|VM)_[A-Z0-9_]+\\s*:\\s*", "")
        .trim

    results
      .filterNot(_.passed)
      .filter(r => r.severity match
        case RuleSeverity.Warning | RuleSeverity.Error => true
        case RuleSeverity.Info                         => false
      )
      .map(r => sanitizeRuleMessage(r.message))
      .filter(_.nonEmpty)

  private def computeScoreAndStatus(
    rawPython: String,
    tests: Seq[PythonTestResult],
    runtimeScore: Option[Double],
    runtimeStatus: Option[PythonRunStatus],
    testsEnabled: Boolean
  ): (Double, FeedbackStatus) =
    val trimmed = rawPython.trim
    if trimmed.isEmpty then
      (0.0, FeedbackStatus.NOT_STARTET)
    else if !testsEnabled then
      (1.0, FeedbackStatus.IN_PROGRESS)
    else
      val score = runtimeScore.getOrElse(
        if tests.isEmpty then 0.0
        else math.max(0.0, math.min(1.0, tests.count(_.passed).toDouble / tests.size))
      )
      val status = runtimeStatus match
        case Some(PythonRunStatus.Success) if tests.nonEmpty && tests.forall(_.passed) && score >= 1.0 => FeedbackStatus.FINISHED
        case Some(PythonRunStatus.RuntimeError)            => FeedbackStatus.IN_PROGRESS
        case Some(PythonRunStatus.Success)                 => FeedbackStatus.IN_PROGRESS
        case Some(PythonRunStatus.Failed)                  => FeedbackStatus.IN_PROGRESS
        case None if tests.isEmpty                         => FeedbackStatus.IN_PROGRESS
        case None if tests.exists(!_.passed)               => FeedbackStatus.IN_PROGRESS
        case None                                          => FeedbackStatus.IN_PROGRESS
      (score, status)

  private def buildSummary(
    tests: Seq[PythonTestResult],
    normalizedScore: Double,
    humanLanguage: HumanLanguage
  ): String =
    val isGerman = humanLanguage == AppLanguage.German
    if tests.isEmpty then
      if isGerman then "Noch keine Tests ausgef\u00FChrt."
      else "No tests were executed yet."
    else
      val total = tests.size
      val passed = tests.count(_.passed)
      val percent = f"${normalizedScore * 100}%.1f%%"
      if isGerman then s"$passed von $total Tests bestanden ($percent)."
      else s"Passed $passed of $total tests ($percent)."
