package it.evadid.workbook.interactions.programming.feedbackdemo.service

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.workbook.interactions.programming.feedbackdemo.model.{BlockFeedbackRequest, PythonRunStatus, PythonRuntimeOutcome, PythonTestResult, BlockFeedbackResult}
import it.evadid.vm.analysis.PythonSourceFacts

/** Composes the demo tutor's feedback from the answer's test results and the derived test plan; the static rules'
  * findings are shown live beside the code, not repeated here.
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
      outcome: PythonRuntimeOutcome
  ): BlockFeedbackResult =
    val rawPython = request.pythonSource
    val hints0 =
      collectGeneralHints(
        rawPython = rawPython,
        tests = outcome.tests,
        runtimeError = outcome.runtimeError,
        planHints = plan.derivedHints,
        humanLanguage = request.humanLanguage
      )
    val normalizedScore = computeScore(rawPython, outcome.tests, outcome.normalizedScore)
    val summary = sanitizeStudentMessage(buildSummary(outcome.tests, normalizedScore, request.humanLanguage))

    val allTestsPassed = outcome.tests.nonEmpty && outcome.tests.forall(_.passed) &&
      outcome.runStatus.contains(PythonRunStatus.Success) && outcome.runtimeError.isEmpty
    // "Orphaned" functions, irrelevant to the exercise: a student pastes in `def merge_sorted(...)` when working on a
    // Fibonacci exercise and never calls it.
    val orphanedDefs =
      if request.isScriptExercise then PythonSourceFacts.of(rawPython).unusedFunctions.map(_.name) else Seq.empty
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
          else if single then Seq(s"The following function is defined but never called and is unrelated to this exercise: $names. You can remove it.")
          else Seq(s"The following functions are defined but never called and are unrelated to this exercise: $names. You can remove them.")
        else Seq.empty

        Seq(buildIntelligentPassFeedback(
          humanLanguage = request.humanLanguage,
          rawPython = rawPython,
          isScriptExercise = request.isScriptExercise,
          deadCodeIssues = deadCodeIssues ++ orphanHints,
          perfSuggestions = perfSuggestions,
          styleSuggestions = styleSuggestions
        ))
      else hints0

    val hints = hintsRaw.map(sanitizeStudentMessage).filter(_.nonEmpty)

    val displayHints = if hints.nonEmpty then hints else Seq(summary)
    BlockFeedbackResult(
      summary = summary,
      tests = outcome.tests,
      generalHints = hints,
      displayHints = displayHints,
      allTestsPassed = allTestsPassed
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
      humanLanguage: HumanLanguage
  ): Seq[String] =
    val runtimeHints =
      runtimeError.toSeq ++
        tests
          .filterNot(_.passed)
          .flatMap(_.message)
          .filterNot(isRedundantTestMessage)
    val distinctPlanHints = planHints.map(_.trim).filter(_.nonEmpty).distinct
    val distinctRuntimeHints = runtimeHints.map(_.trim).filter(_.nonEmpty).distinct

    if rawPython.trim.isEmpty then
      distinctPlanHints
    else if distinctPlanHints.nonEmpty then
      Seq(distinctPlanHints.mkString("\n\n").trim)
    else
      distinctRuntimeHints

  /** The share of passed tests: none for an empty answer, else as the results state it or counted. */
  private def computeScore(rawPython: String, tests: Seq[PythonTestResult], runtimeScore: Option[Double]): Double =
    if rawPython.trim.isEmpty then 0.0
    else runtimeScore.getOrElse(
      if tests.isEmpty then 0.0 else math.max(0.0, math.min(1.0, tests.count(_.passed).toDouble / tests.size)))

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
