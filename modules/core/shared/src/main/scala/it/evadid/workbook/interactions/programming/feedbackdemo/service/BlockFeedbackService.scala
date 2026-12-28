package it.evadid.workbook.interactions.programming.feedbackdemo.service

import it.evadid.workbook.interactions.gpt.LlmHintLoop
import it.evadid.workbook.interactions.programming.feedbackdemo.ai.{PromptTemplates, QualityGate, QualityViolation}
import it.evadid.workbook.interactions.programming.feedbackdemo.diagnosis.{DiagnosisAdapters, DiagnosisEngine}
import it.evadid.workbook.interactions.programming.feedbackdemo.decision.{BlockFeedbackSignals, DecisionLayer}
import it.evadid.workbook.interactions.programming.feedbackdemo.model.{BlockFeedbackRequest, BlockFeedbackResult, PythonRunStatus, PythonRuntimeOutcome}
import it.evadid.vm.analysis.PythonSourceFacts
import it.evadid.workbook.interactions.programming.feedbackdemo.rules.PythonStaticRules

import scala.concurrent.{ExecutionContext, Future}
import scala.util.control.NonFatal

/** The demo tutor's pipeline: from a submission and its test results, the static rules, a decision on the main issue
  * and a diagnosis, then a hint, written by the LLM where the tests failed (checked by [[QualityGate]], rewritten up
  * to [[QualityGate.maxRewriteAttempts]] times) and else, or where the LLM fails, a deterministic draft.
  */
object BlockFeedbackService:

  /** The tutor's feedback, the LLM's accepted (or passed-through) hint if it asked one, how often the LLM rewrote it
    * and the quality gate's reasons against its last answer.
    */
  final case class TutorFeedback(feedback: BlockFeedbackResult, aiHint: Option[String], llmRewriteCount: Int = 0,
      llmLastGateReasons: Seq[QualityViolation] = Nil)

  private[feedbackdemo] def limitFeedbackWords(text: String, maxWords: Int): String =
    if maxWords <= 0 then ""
    else
      val lines = text.replace("\r\n", "\n").split("\n", -1).toIndexedSeq
      val firstStep = lines.indexWhere(_.trim.matches("^\\d+\\.\\s+.+"))
      val minimumLines = if firstStep >= 0 then firstStep + 1 else 1
      val withinBudget = lines.scanLeft(0) { (count, line) =>
        count + line.split("\\s+").count(_.nonEmpty)
      }.drop(1).takeWhile(_ <= maxWords).size
      // Keep the explanation and first step complete, even across the word limit.
      lines.take(math.max(minimumLines, withinBudget)).mkString("\n").trim

  /** The tutor's feedback on `request`, whose tests ended as `outcome`; `ask` asks the LLM for a hint through the hint
    * loop ([[LlmHintLoop]]), with the session's LLM.
    */
  def generateFeedback(
      request: BlockFeedbackRequest,
      outcome: PythonRuntimeOutcome,
      ask: LlmHintLoop.Ask[String, QualityViolation] => Future[LlmHintLoop.Outcome[String, QualityViolation]]
  )(using ExecutionContext): Future[TutorFeedback] =
    val testPlan = BlockFeedbackTestFactory.deriveTestPlan(request)

    val rawPython = request.pythonSource
    val pythonRules = PythonStaticRules.runAll(rawPython)

    val baseSignals = BlockFeedbackSignals.from(request, pythonRules, outcome)
    val decision = DecisionLayer.route(baseSignals)
    val templateId = DecisionLayer.templateIdFor(decision.primaryIssue)
    val signals = baseSignals.copy(decision = Some(decision), templateId = Some(templateId))

    val diagnosis0 = DiagnosisEngine.build(request, testPlan, signals, decision)
    val diagnosis = DiagnosisAdapters.applyAdapters(diagnosis0, request, testPlan, signals, decision)


    val hasRuntimeOrTestIssue =
      outcome.runtimeError.exists(_.nonEmpty) ||
        outcome.runStatus.exists(_ != PythonRunStatus.Success) ||
        outcome.tests.exists(!_.passed)

    // A submission the decision judges correct gets no LLM failure review.
    val judgedCorrect = decision.primaryIssue == DecisionLayer.IssueType.CORRECT

    val llmEligible = hasRuntimeOrTestIssue && !judgedCorrect
    val nameCheck = FunctionNameChecker.check(rawPython, testPlan, outcome.tests)
    val testPlanEffective = nameCheck.hintOption(request.humanLanguage) match
      case Some(hint) => testPlan.copy(derivedHints = Seq(hint) ++ testPlan.derivedHints)
      case None => testPlan
    val studentHasNoFunction =
      !request.isScriptExercise && nameCheck.definedFunctions.isEmpty
    val isTrivialScriptSubmission = request.isScriptExercise && PythonSourceFacts.of(rawPython).statementLines < 2
    val llmEligibleEffective = llmEligible && !nameCheck.hasMismatch && !studentHasNoFunction && !isTrivialScriptSubmission

    val visibleTestNames = testPlanEffective.visibleTests.map(_.name)

    def normalizeStudentFacingText(text: String): String =
      if text == null || text.isEmpty then ""
      else {
        val withoutTestNames =
          visibleTestNames
            .distinct
            .filter(_.nonEmpty)
            .foldLeft(text) { (acc, name) =>
              acc
                .replace(s"$name test", "the failing case")
            }

        // Reduce test-centric phrasing to student-centric phrasing.
        val rewritten =
          withoutTestNames
            // Never leak internal rule IDs.
            .replaceAll("\\b(?:PY|VM)_[A-Z0-9_]+\\s*:\\s*", "")
            .replaceAll("(?i)\\bthe test expects\\b", "Expected behavior")
            .replaceAll("(?i)\\brun (the )?([a-zA-Z0-9_\\-]+ )?test\\b", "run your code again on the failing case")
            .replaceAll("(?i)^and here's what went wrong:\\s*", "")

        rewritten.trim
      }

    val promptOpt =
      if llmEligibleEffective then
        val hiddenTestDefMap = testPlanEffective.hiddenTests.map(t => t.name -> t).toMap
        val hiddenTestHintMap: Map[String, String] =
          outcome.tests
            .filterNot(_.passed)
            .filterNot(t => visibleTestNames.contains(t.name))
            .flatMap { t =>
              hiddenTestDefMap.get(t.name)
                .flatMap(_.hint)
                .map(hint => t.name -> hint)
            }
            .toMap
        Some(
          PromptTemplates.buildPrompt(
            signals,
            diagnosis,
            decision,
            request.humanLanguage,
            visibleTestNames,
            request.exerciseText,
            rawPython,
            request.isScriptExercise,
            hiddenTestHintMap
          )
        )
      else None

    val fallbackCandidate = PromptTemplates.deterministicDraft(signals, decision, request.humanLanguage, request.isScriptExercise, visibleTestNames)

    def planWithCandidateOrFallback(candidate: String): BlockFeedbackTestPlan =
      promptOpt match
        case Some(prompt) =>
          val gated = QualityGate.enforce(candidate, prompt.constraints, prompt.testNames, rawPython)

          if gated.passed then
            testPlanEffective.copy(derivedHints = testPlanEffective.derivedHints ++ Seq(normalizeStudentFacingText(gated.finalText)))
          else if QualityGate.allowImperfectPassthrough && !gated.violations.exists(_.isInstanceOf[QualityViolation.TooFewSteps]) then
            val passthroughText = limitFeedbackWords(
              normalizeStudentFacingText(gated.finalText),
              prompt.constraints.maxWords
            )
            if passthroughText.nonEmpty then
              testPlanEffective.copy(derivedHints = testPlanEffective.derivedHints ++ Seq(passthroughText))
            else testPlanEffective
          else
            val fallbackGated = QualityGate.enforce(fallbackCandidate, prompt.constraints, prompt.testNames, rawPython)
            val fallbackText = limitFeedbackWords(
              normalizeStudentFacingText(fallbackGated.finalText),
              prompt.constraints.maxWords
            )
            if fallbackText.nonEmpty then
              testPlanEffective.copy(derivedHints = testPlanEffective.derivedHints ++ Seq(fallbackText))
            else testPlanEffective
        case None =>
          testPlanEffective

    val basePlanHintsCount = testPlanEffective.derivedHints.size

    /** The plan with the AI hint, the number of LLM rewrites, the quality gate's last reasons and the LLM's answer. */
    final case class PlanWithAi(plan: BlockFeedbackTestPlan, llmRewriteCount: Int = 0, llmLastGateReasons: Seq[QualityViolation] = Seq.empty,
        aiAnswer: Option[String] = None)

    val planWithAiFuture: Future[PlanWithAi] =
      if llmEligibleEffective then
        val prompt = promptOpt.get

        def gate(candidate: String) = QualityGate.enforce(candidate, prompt.constraints, prompt.testNames, rawPython)

        val question = LlmHintLoop.Ask[String, QualityViolation]("", prompt.prompt,
          candidate => {
            val gated = gate(candidate)
            if gated.passed then LlmHintLoop.Check.Accepted(candidate) else LlmHintLoop.Check.Rejected(gated.violations)
          },
          maxRetries = QualityGate.maxRewriteAttempts - 1,
          retry = (_, rejected, violations) => QualityGate.buildCorrectionPrompt(violations, prompt.prompt, rejected))
        ask(question).map { asked =>
          // A rejected last answer may still pass through ([[QualityGate.allowImperfectPassthrough]]).
          val candidate = asked.accepted.orElse(asked.conversation.messages.lastOption.map(_.text)).getOrElse(fallbackCandidate)
          PlanWithAi(planWithCandidateOrFallback(candidate), asked.retries, if asked.accepted.isDefined then Nil else asked.reasons,
            Some(candidate))
        }.recover { case NonFatal(_) => PlanWithAi(planWithCandidateOrFallback(fallbackCandidate)) }

      else if hasRuntimeOrTestIssue && !nameCheck.hasMismatch then
        // name mismatch: rename hint already present, skip unrelated fallback draft
        Future.successful(PlanWithAi(testPlanEffective.copy(
          derivedHints = testPlanEffective.derivedHints ++ Seq(fallbackCandidate)
        )))
      else
        Future.successful(PlanWithAi(testPlanEffective))

    planWithAiFuture.map { found =>
      val feedback = BlockFeedbackFeedbackBuilder.buildFeedback(request, found.plan, outcome)
      val aiHint = found.aiAnswer.filter(_ => found.plan.derivedHints.size > basePlanHintsCount)
      TutorFeedback(feedback, aiHint, found.llmRewriteCount, found.llmLastGateReasons)
    }
