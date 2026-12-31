package it.evadid.workbook.interactions.programming.feedbackdemo.service

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.workbook.interactions.programming.feedbackdemo.model.{BlockFeedbackRequest, PythonRuntimeOutcome, PythonTestResult, BlockFeedbackResult}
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

  private def detectDeadCodeIssues(facts: PythonSourceFacts, humanLanguage: HumanLanguage): Seq[String] =
    val isGerman = humanLanguage == AppLanguage.German
    facts.underscoreVariables.map(variable =>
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
    val normalizedScore = if rawPython.trim.isEmpty then 0.0 else outcome.score.getOrElse(0.0)
    val summary = sanitizeStudentMessage(buildSummary(outcome.tests, normalizedScore, request.humanLanguage))

    val allTestsPassed = outcome.allPassed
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
          perfSuggestions = perfSuggestions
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
      perfSuggestions: Seq[String]
  ): String =
    val isGerman = humanLanguage == AppLanguage.German
    val baseline =
      if isGerman then "Gut gemacht! Du hast die Aufgabe gelöst."
      else "Nice work! You've solved the exercise."
    val allIssues = deadCodeIssues ++ perfSuggestions
    if allIssues.isEmpty then baseline
    else
      val improvements =
        deadCodeIssues.headOption.map(issue => if isGerman then s"Eine kleine Aufräumaktion: $issue" else s"A small cleanup: $issue").toSeq ++
          perfSuggestions.headOption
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
          .map(_.description)
    val distinctPlanHints = planHints.map(_.trim).filter(_.nonEmpty).distinct
    val distinctRuntimeHints = runtimeHints.map(_.trim).filter(_.nonEmpty).distinct

    if rawPython.trim.isEmpty then
      distinctPlanHints
    else if distinctPlanHints.nonEmpty then
      Seq(distinctPlanHints.mkString("\n\n").trim)
    else
      distinctRuntimeHints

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
