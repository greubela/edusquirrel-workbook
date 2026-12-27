package it.evadid.workbook.interactions.programming.feedbackdemo.rules

import it.evadid.vm.analysis.{PythonSourceFacts, ReadingDiagnostics}
import it.evadid.vm.diagnostics.{Diagnostic, DiagnosticKind, Severity}
import it.evadid.vm.state.ProgrammingStateTextBased

import it.evadid.core.datastructures.language.{AppLanguage, LanguageSelection}
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.vm.conversion.layer.LayoutStyle

/**
  * Static rules on a Python text. The layout rules (line count and length, trailing whitespace, blank lines) read its
  * lines, as layout is all they check; the others read what the program does from its Parsed tree
  * ([[PythonSourceFacts]]), which the client's feedback reads too.
  */
object PythonStaticRules {

  private val MaxRecommendedLineLength = 100
  private val MaxRecommendedBlankStreak = LayoutStyle.python.maxBlankLines
  private val MaxRecommendedPrintStatements = 3

  private def t(lang: HumanLanguage)(de: String, en: String): String =
    if lang == AppLanguage.German then de else en

  def runAll(rawCode: String, humanLanguage: HumanLanguage = LanguageSelection.defaultHuman): Seq[RuleResult] = {
    val normalized = Option(rawCode).getOrElse("").replace("\r\n", "\n")

    if normalized.trim.isEmpty then List(emptyCodeRule(humanLanguage))
    else {
      val lines = normalized.split("\n", -1).toIndexedSeq
      val facts = PythonSourceFacts.of(normalized)
      List(
        nonEmptyRule(humanLanguage),
        lineCountRule(lines, humanLanguage),
        longLinesRule(lines, humanLanguage),
        trailingWhitespaceRule(lines, humanLanguage),
        blankLinesRule(lines, humanLanguage),
        incompleteCodeRule(humanLanguage),
        printSpamRule(facts, humanLanguage)
      ) ++ RiskWarnings.flatMap(_.check(facts, humanLanguage)) ++
        unusedImportsRule(facts, humanLanguage) ++
        missingReturnRule(facts, humanLanguage) ++
        diagnosticsRules(normalized, humanLanguage)
    }
  }

  private def passedRule(id: String, category: String, message: String, details: Option[String] = None): RuleResult =
    RuleResult(id = id, category = category, severity = RuleSeverity.Info, passed = true, message = message, details = details)

  private def failedRule(id: String, category: String, severity: RuleSeverity, message: String, details: Option[String]): RuleResult =
    RuleResult(id = id, category = category, severity = severity, passed = false, message = message, details = details)

  /** 1-based numbers of the selected lines, as the style rules report them. */
  private def lineNumbersDetail(selected: Seq[(String, Int)]): String =
    selected.map { case (_, idx) => idx + 1 }.mkString("Zeilen: ", ", ", "")

  private def emptyCodeRule(lang: HumanLanguage): RuleResult =
    RuleResult(
      id = "PY_EMPTY",
      category = "PYTHON_STRUCTURE",
      severity = RuleSeverity.Error,
      passed = false,
      message = t(lang)(
        "Es wurde kein Python-Code gefunden. Füge zunächst eine Lösung ein, bevor weitere Analysen sinnvoll sind.",
        "No Python code found. Add a solution first before further analysis makes sense."
      ),
      details = Some("Leerer oder nur aus Whitespace bestehender Code.")
    )

  private def nonEmptyRule(lang: HumanLanguage): RuleResult =
    passedRule("PY_NON_EMPTY", "PYTHON_STRUCTURE",
      t(lang)("Es liegt ausführbarer Python-Code vor.", "Executable Python code is present."))

  /** Counts only non-empty lines. */
  private def lineCountRule(lines: IndexedSeq[String], lang: HumanLanguage): RuleResult = {
    val nonEmptyLineCount = lines.count(_.trim.nonEmpty)
    passedRule("PY_LINECOUNT", "PYTHON_METRICS",
      t(lang)(
        s"Dein Python-Code enthält $nonEmptyLineCount nicht-leere Zeile(n).",
        s"Your Python code contains $nonEmptyLineCount non-empty line(s)."
      ),
      Some(nonEmptyLineCount.toString))
  }

  private def longLinesRule(lines: IndexedSeq[String], lang: HumanLanguage): RuleResult = {
    val longLines = lines.zipWithIndex.filter { case (line, _) => line.length > MaxRecommendedLineLength }
    if longLines.nonEmpty then {
      val count = longLines.size
      failedRule("PY_LONG_LINES", "PYTHON_STYLE", RuleSeverity.Warning,
        t(lang)(
          s"$count Zeile(n) sind länger als $MaxRecommendedLineLength Zeichen. Kürzere Zeilen verbessern die Lesbarkeit.",
          s"$count line(s) are longer than $MaxRecommendedLineLength characters. Shorter lines improve readability."
        ),
        Some(lineNumbersDetail(longLines)))
    } else
      passedRule("PY_LONG_LINES", "PYTHON_STYLE",
        t(lang)(
          s"Keine Zeile überschreitet die empfohlene maximale Länge von $MaxRecommendedLineLength Zeichen.",
          s"No line exceeds the recommended maximum length of $MaxRecommendedLineLength characters."
        ))
  }

  private def trailingWhitespaceRule(lines: IndexedSeq[String], lang: HumanLanguage): RuleResult = {
    val trailing = lines.zipWithIndex.filter { case (line, _) =>
      line.nonEmpty && (line.endsWith(" ") || line.endsWith("\t"))
    }
    if trailing.nonEmpty then
      failedRule("PY_TRAILING_WHITESPACE", "PYTHON_STYLE", RuleSeverity.Info,
        t(lang)(
          "Einige Zeilen enthalten Leerzeichen am Zeilenende. Diese kannst du normalerweise entfernen.",
          "Some lines contain trailing whitespace. You can usually remove it."
        ),
        Some(lineNumbersDetail(trailing)))
    else
      passedRule("PY_TRAILING_WHITESPACE", "PYTHON_STYLE",
        t(lang)(
          "Es wurden keine unnötigen Leerzeichen am Zeilenende gefunden.",
          "No trailing whitespace found."
        ))
  }

  /** Consecutive blank lines. */
  private def blankLinesRule(lines: IndexedSeq[String], lang: HumanLanguage): RuleResult = {
    val maxBlankStreak = computeMaxBlankStreak(lines)
    if maxBlankStreak > MaxRecommendedBlankStreak then
      failedRule("PY_BLANK_LINES", "PYTHON_STYLE", RuleSeverity.Info,
        t(lang)(
          s"Es gibt Blöcke mit mehr als $MaxRecommendedBlankStreak aufeinanderfolgenden Leerzeilen. Versuche, leere Zeilen sparsamer einzusetzen.",
          s"There are blocks with more than $MaxRecommendedBlankStreak consecutive blank lines. Try to use blank lines more sparingly."
        ),
        Some(s"Maximaler Block leerer Zeilen: $maxBlankStreak"))
    else
      passedRule("PY_BLANK_LINES", "PYTHON_STYLE",
        t(lang)("Leerzeilen werden moderat eingesetzt.", "Blank lines are used moderately."))
  }

  private def incompleteCodeRule(lang: HumanLanguage): RuleResult =
    passedRule("PY_INCOMPLETE_CODE", "PYTHON_SEMANTICS",
      t(lang)(
        "Es wurden keine offensichtlichen Platzhalter gefunden.",
        "No obvious placeholders found."
      ))

  /** What reading the program finds ([[ReadingDiagnostics]], as the editors show it): code it cannot read or represent,
    * each by its kind, at its line.
    */
  private def diagnosticsRules(code: String, lang: HumanLanguage): Seq[RuleResult] =
    ReadingDiagnostics.of(ProgrammingStateTextBased.readModule(code, Python), Set.empty) match {
      case Seq() => Seq(passedRule("PY_DIAGNOSTICS", "PYTHON_SEMANTICS",
        t(lang)("Der Code ist vollständig lesbar und unterstützt.", "The code is fully readable and supported.")))
      case found => found.map(diagnosticRule(_, lang))
    }

  private def diagnosticRule(found: Diagnostic, lang: HumanLanguage): RuleResult = {
    val (id, de, en) = found.kind match {
      case DiagnosticKind.Unreadable => ("PY_UNREADABLE", "Nicht lesbarer Code", "Unreadable code")
      case DiagnosticKind.Unsupported(_) => ("PY_UNSUPPORTED", "Nicht unterstützter Code", "Unsupported code")
      case DiagnosticKind.UnknownName => ("PY_UNKNOWN_NAME", "Unbekannter Name", "Unknown name")
      case DiagnosticKind.Redeclared => ("PY_REDECLARED", "Erneut deklariert", "Declared again")
      case DiagnosticKind.Redefined => ("PY_REDEFINED", "Erneut definiert", "Defined again")
      // Reading reports none of the pipeline's kinds; should one arrive, it is a note.
      case _: (DiagnosticKind.AppliedPattern | DiagnosticKind.BehaviorDifference) | DiagnosticKind.Loss | DiagnosticKind.Notice =>
        ("PY_NOTE", "Hinweis", "Note")
    }
    val severity = if found.severity == Severity.Error then RuleSeverity.Error else RuleSeverity.Warning
    failedRule(id, "PYTHON_SEMANTICS", severity, t(lang)(s"$de: ${found.subject}", s"$en: ${found.subject}"),
      found.location.map(_.span.startLine.toString))
  }

  private def printSpamRule(facts: PythonSourceFacts, lang: HumanLanguage): RuleResult = {
    val printCount = facts.printCalls
    if printCount > MaxRecommendedPrintStatements then
      failedRule("PY_PRINT_SPAM", "PYTHON_STYLE", RuleSeverity.Warning,
        t(lang)(
          s"Es wurden $printCount 'print'-Anweisungen gefunden. Entferne Debug-Ausgaben oder reduziere die Anzahl deutlich.",
          s"Found $printCount print statements. Remove debug output or reduce it significantly."
        ),
        Some(printCount.toString))
    else
      passedRule("PY_PRINT_SPAM", "PYTHON_STYLE",
        t(lang)(
          s"Die Anzahl von 'print'-Ausgaben ($printCount) ist moderat.",
          s"The number of print statements ($printCount) is moderate."
        ),
        Some(printCount.toString))
  }

  /** A semantic warning reported only when the program does what it warns of. */
  private final case class RiskWarning(id: String, found: PythonSourceFacts => Boolean, de: String, en: String) {
    def check(facts: PythonSourceFacts, lang: HumanLanguage): Option[RuleResult] =
      Option.when(found(facts))(failedRule(id, "PYTHON_SEMANTICS", RuleSeverity.Warning, t(lang)(de, en), None))
  }

  private val RiskWarnings: List[RiskWarning] = List(
    // input() is non-deterministic and blocks in many graders.
    RiskWarning("PY_INPUT_USAGE", _.inputCalls > 0,
      "Dein Code nutzt input(). In automatischen Tests gibt es oft keine interaktive Eingabe; nutze stattdessen Funktionsparameter.",
      "Your code uses input(). In automated tests there is often no interactive input; use function parameters instead."),
    // A while True loop is often infinite.
    RiskWarning("PY_WHILE_TRUE", _.endlessLoops > 0,
      "Es wurde 'while True' gefunden. Prüfe, ob die Schleife sicher beendet wird (sonst droht Timeout).",
      "Found 'while True'. Make sure the loop terminates safely (otherwise you may hit a timeout)."),
    // time.sleep is slow and may cause timeouts.
    RiskWarning("PY_SLEEP_USAGE", _.sleepCalls > 0,
      "time.sleep() verlangsamt Tests und kann zu Timeouts führen. Entferne Sleeps in Abgaben.",
      "time.sleep() slows down tests and may cause timeouts. Remove sleeps from submissions."),
    RiskWarning("PY_RANDOM_USAGE", _.randomUses > 0,
      "Zufall (random) kann Tests nicht-deterministisch machen. Falls nötig, setze einen festen Seed oder vermeide Randomness.",
      "Randomness (random) can make tests non-deterministic. If needed, set a fixed seed or avoid randomness.")
  )

  /** Reported only when the code imports something. */
  private def unusedImportsRule(facts: PythonSourceFacts, lang: HumanLanguage): Option[RuleResult] = {
    val unusedImports = facts.unusedImports
    if unusedImports.nonEmpty then {
      val detail = unusedImports.map(imported => s"line ${imported.line}: '${imported.name}'").mkString(", ")
      Some(failedRule("PY_UNUSED_IMPORTS", "PYTHON_STYLE", RuleSeverity.Warning,
        t(lang)(
          s"${unusedImports.size} nicht verwendete(r) Import(s): $detail.",
          s"${unusedImports.size} unused import(s): $detail."
        ),
        Some(detail)))
    } else Option.when(facts.imports.nonEmpty)(
      passedRule("PY_UNUSED_IMPORTS", "PYTHON_STYLE", t(lang)("Alle Importe werden verwendet.", "All imports are used.")))
  }

  /** Reported only when the code defines module functions; stub bodies need no `return`. */
  private def missingReturnRule(facts: PythonSourceFacts, lang: HumanLanguage): Option[RuleResult] =
    Option.when(facts.functions.nonEmpty) {
      val missingReturn = facts.functions.filter(function => !function.returns && !function.stub)
        .map(function => s"'${function.name}' (line ${function.line})")
      if missingReturn.nonEmpty then {
        val detail = missingReturn.mkString(", ")
        failedRule("PY_MISSING_RETURN", "PYTHON_SEMANTICS", RuleSeverity.Warning,
          t(lang)(
            s"Folgende Funktion(en) fehlt ein 'return': $detail.",
            s"The following function(s) appear to have no 'return': $detail."
          ),
          Some(detail))
      } else
        passedRule("PY_MISSING_RETURN", "PYTHON_SEMANTICS",
          t(lang)(
            "Alle Funktionen enthalten mindestens ein 'return'.",
            "All functions contain at least one 'return' statement."
          ))
    }

  private def computeMaxBlankStreak(lines: IndexedSeq[String]): Int = {
    val (longest, current) = lines.foldLeft((0, 0)) { case ((max, streak), line) =>
      if line.trim.isEmpty then (max, streak + 1) else (math.max(max, streak), 0)
    }
    math.max(longest, current)
  }
}
