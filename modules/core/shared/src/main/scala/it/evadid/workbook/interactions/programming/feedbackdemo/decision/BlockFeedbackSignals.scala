package it.evadid.workbook.interactions.programming.feedbackdemo.decision

import it.evadid.workbook.interactions.programming.feedbackdemo.model.{BlockFeedbackRequest, PythonRuntimeOutcome}
import it.evadid.vm.analysis.PythonSourceFacts
import it.evadid.workbook.interactions.programming.feedbackdemo.rules.{RuleResult, RuleSeverity}

/**
  * Internal, centralized data container for downstream analytics/ML.
  *
  * This is intentionally NOT part of the UI feedback result; it's a clean
  * data pipeline object that can later be fed into a mini-ML model.
  */
final case class BlockFeedbackSignals(
    rawPython: String,
    pythonRules: Seq[RuleResult],
    vmRules: Seq[RuleResult],
    runtimeOutcome: PythonRuntimeOutcome,
    linesOfCode: Int,
    nonEmptyLineCount: Int,
    commentLineCount: Int,
    blankLineCount: Int,
    printCount: Int,
    inputCallCount: Int = 0,
    randomCallCount: Int = 0,
    hasPassStatement: Boolean = false,
    boundaryHintScore: Int = 0,
    stdoutLineCount: Int,
    stderrLineCount: Int,
    decision: Option[DecisionLayer.Decision] = None,
    templateId: Option[String] = None
)

object BlockFeedbackSignals {

  def from(
      request: BlockFeedbackRequest,
      pythonRules: Seq[RuleResult],
      vmRules: Seq[RuleResult],
      runtimeOutcome: PythonRuntimeOutcome
  ): BlockFeedbackSignals =
    val raw = Option(request.pythonSource).getOrElse("")
    val normalized = raw.replace("\r\n", "\n")
    val lines = normalized.split("\n", -1).toIndexedSeq

    val nonEmpty = lines.count(_.trim.nonEmpty)
    val blank = lines.count(_.trim.isEmpty)
    val comment = lines.count(line => line.trim.startsWith("#"))

    val loc = lines.count { line =>
      val t = line.trim
      t.nonEmpty && !t.startsWith("#")
    }

    // What the code does is read from its tree, as the core rules read it; the line counts are layout.
    val facts = PythonSourceFacts.of(normalized)
    val boundaryHintScore = computeBoundaryHintScore(runtimeOutcome)

    val stdoutLines = countOutputLines(runtimeOutcome.stdout.getOrElse(""))
    val stderrLines = countOutputLines(runtimeOutcome.stderr.getOrElse(""))

    BlockFeedbackSignals(
      rawPython = raw,
      pythonRules = pythonRules,
      vmRules = vmRules,
      runtimeOutcome = runtimeOutcome,
      linesOfCode = loc,
      nonEmptyLineCount = nonEmpty,
      commentLineCount = comment,
      blankLineCount = blank,
      printCount = facts.printCalls,
      inputCallCount = facts.inputCalls,
      randomCallCount = facts.randomUses,
      hasPassStatement = facts.passStatements > 0,
      boundaryHintScore = boundaryHintScore,
      stdoutLineCount = stdoutLines,
      stderrLineCount = stderrLines
    )

  private def countOutputLines(output: String): Int =
    val normalized = Option(output).getOrElse("").replace("\r\n", "\n")
    if normalized.isEmpty then 0
    else normalized.split("\n", -1).count(_.nonEmpty)

  private def computeBoundaryHintScore(runtimeOutcome: PythonRuntimeOutcome): Int =
    val failing = runtimeOutcome.tests.filterNot(_.passed)
    if failing.isEmpty then 0
    else {
      val texts = failing.flatMap(t => Seq(t.name, t.expected, t.actual) ++ t.message.toSeq).map(_.toLowerCase)
      val markers = Seq("empty", "single", "one", "edge", "boundary", "negative", "zero", "[]", "-", "0")
      markers.count(m => texts.exists(_.contains(m)))
    }

  private[decision] def countFailed(results: Seq[RuleResult], severity: RuleSeverity): Int =
    results.count(r => !r.passed && r.severity == severity)
}
