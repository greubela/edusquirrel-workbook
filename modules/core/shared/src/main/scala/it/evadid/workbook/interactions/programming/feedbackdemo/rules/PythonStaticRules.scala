package it.evadid.workbook.interactions.programming.feedbackdemo.rules

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.analysis.{PythonSourceFacts, ReadingDiagnostics}
import it.evadid.vm.conversion.layer.{LayoutStyle, Messages, SourceLines, SourceSpan}
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.diagnostics.{CodeLocation, CodeSmell, Diagnostic, Severity}
import it.evadid.vm.state.ProgrammingStateTextBased

/**
  * Static rules on a Python text, each place that breaks one a [[Diagnostic]] of kind
  * [[it.evadid.vm.diagnostics.DiagnosticKind.CodeSmell]] at its lines. The layout rules (line length, trailing
  * whitespace, blank lines) read its lines, as layout is all they check; the others read what the program does from its
  * Parsed tree ([[PythonSourceFacts]]), which the client's feedback reads too. What reading finds
  * ([[ReadingDiagnostics]], as the editors show it) follows as reading reports it.
  */
object PythonStaticRules {

  private val MaxRecommendedLineLength = 100
  private val MaxRecommendedBlankStreak = LayoutStyle.python.maxBlankLines
  private val MaxRecommendedPrintStatements = 3

  def runAll(rawCode: String): Seq[Diagnostic] = {
    val normalized = Option(rawCode).getOrElse("").replace("\r\n", "\n")

    if normalized.trim.isEmpty then
      Seq(Diagnostic.codeSmell(CodeSmell.EmptyProgram, Severity.Error, Messages("CodeSmell-EmptyCode")))
    else {
      val module = ProgrammingStateTextBased.readModule(normalized, Python)
      val places = Places(normalized, module.module.id)
      val facts = PythonSourceFacts.of(normalized)
      longLines(places) ++ trailingWhitespace(places) ++ blankLines(places) ++ printCalls(facts) ++
        RiskWarnings.collect { case (found, warning) if found(facts) => warning } ++ unusedImports(facts, places) ++ missingReturns(facts, places) ++
        ReadingDiagnostics.of(module, Set.empty)
    }
  }

  /** The lines of `text`, the text of module `module`, and the locations of lines in it. */
  private final case class Places(text: String, module: ModuleId) {
    private val source = SourceLines(text)
    val lines: IndexedSeq[String] = (1 to source.lineCount).map(source.lineText)

    /** Lines `first` to `last` (1-based), without the break after the last. */
    def at(first: Int, last: Int): Option[CodeLocation] = {
      val start = source.offset(first, 1)
      val end = SourceLines.lineEnd(text, source.offset(last, 1))
      Some(CodeLocation(module, SourceSpan(start, end, first, last)))
    }

    def at(line: Int): Option[CodeLocation] = at(line, line)
  }

  private def longLines(places: Places): Seq[Diagnostic] =
    places.lines.zipWithIndex.collect { case (line, index) if line.length > MaxRecommendedLineLength =>
      Diagnostic.codeSmell(CodeSmell.LongLine, Severity.Warning,
        Messages("CodeSmell-LongLine", Messages.number(MaxRecommendedLineLength)), location = places.at(index + 1))
    }

  private def trailingWhitespace(places: Places): Seq[Diagnostic] =
    places.lines.zipWithIndex.collect { case (line, index) if line.nonEmpty && (line.endsWith(" ") || line.endsWith("\t")) =>
      Diagnostic.codeSmell(CodeSmell.TrailingWhitespace, Severity.Info, Messages("CodeSmell-TrailingWhitespace"),
        location = places.at(index + 1))
    }

  /** Each run of more consecutive blank lines than recommended, as the lines it spans. */
  private def blankLines(places: Places): Seq[Diagnostic] = {
    val runs = places.lines.zipWithIndex.foldLeft(Vector.empty[(Int, Int)]) { case (found, (line, index)) =>
      if line.trim.nonEmpty then found
      else found.lastOption match {
        case Some((first, last)) if last == index - 1 => found.init :+ (first, index)
        case _ => found :+ (index, index)
      }
    }
    runs.collect { case (first, last) if last - first + 1 > MaxRecommendedBlankStreak =>
      Diagnostic.codeSmell(CodeSmell.BlankLines, Severity.Info,
        Messages("CodeSmell-BlankLines", Messages.number(MaxRecommendedBlankStreak)), location = places.at(first + 1, last + 1))
    }
  }

  private def printCalls(facts: PythonSourceFacts): Option[Diagnostic] =
    Option.when(facts.printCalls > MaxRecommendedPrintStatements)(
      Diagnostic.codeSmell(CodeSmell.PrintCalls, Severity.Warning, Messages("CodeSmell-PrintCalls", Messages.number(facts.printCalls))))

  /** Semantic warnings, each reported only when the program does what it warns of. */
  private val RiskWarnings: List[(PythonSourceFacts => Boolean, Diagnostic)] = List(
    // input() is non-deterministic and blocks in many graders.
    risk(CodeSmell.InputCall, _.inputCalls > 0, Messages("CodeSmell-InputCall")),
    // A while True loop is often infinite.
    risk(CodeSmell.EndlessLoop, _.endlessLoops > 0, Messages("CodeSmell-EndlessLoop")),
    // time.sleep is slow and may cause timeouts.
    risk(CodeSmell.SleepCall, _.sleepCalls > 0, Messages("CodeSmell-SleepCall")),
    risk(CodeSmell.RandomUse, _.randomUses > 0, Messages("CodeSmell-RandomUse"))
  )

  private def risk(rule: CodeSmell, found: PythonSourceFacts => Boolean, message: MessageText): (PythonSourceFacts => Boolean, Diagnostic) =
    found -> Diagnostic.codeSmell(rule, Severity.Warning, message)

  private def unusedImports(facts: PythonSourceFacts, places: Places): Seq[Diagnostic] =
    facts.unusedImports.map(imported =>
      Diagnostic.codeSmell(CodeSmell.UnusedImport, Severity.Warning, Messages("CodeSmell-UnusedImport", Messages.code(imported.name)),
        imported.name, places.at(imported.line)))

  /** Module functions without a `return`; stub bodies need none. */
  private def missingReturns(facts: PythonSourceFacts, places: Places): Seq[Diagnostic] =
    facts.functions.filter(function => !function.returns && !function.stub).map(function =>
      Diagnostic.codeSmell(CodeSmell.MissingReturn, Severity.Warning, Messages("CodeSmell-MissingReturn", Messages.code(function.name)),
        function.name, places.at(function.line)))
}
