package it.evadid.workbook.interactions.programming.feedbackdemo

import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId, LanguageTexts}
import it.evadid.core.util.error.{FailureCause, SerializedException}
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackEntity}
import it.evadid.workbook.abstractions.grading.{Assessment, GradingImportance, GradingResult, Verdict}
import it.evadid.workbook.abstractions.scaffolding.{AdditionalInfoLlmScaffolding, Hint, HintRequest, ScaffoldingEvidence, WorkbookInteractionScaffolder}
import it.evadid.workbook.interactions.gpt.LlmHintLoop
import it.evadid.workbook.interactions.gpt.chat.{Message, MessengerModel}
import it.evadid.workbook.interactions.programming.{AdditionalProgrammingTestInfo, ProgrammingTestGrader}
import it.evadid.workbook.interactions.programming.feedbackdemo.model.{BlockFeedbackPythonTest, BlockFeedbackRequest, PythonRuntimeOutcome, PythonTestResult, TestEnding}
import it.evadid.workbook.interactions.programming.feedbackdemo.FeedbackDemoExercises.textIn
import it.evadid.workbook.interactions.programming.feedbackdemo.service.BlockFeedbackService
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader

import scala.concurrent.{ExecutionContext, Future}

/** The feedback demo's tutor as the hint scaffolder of a programming exercise that chooses it
  * ([[it.evadid.workbook.interactions.programming.HintScaffolding.DemoTutor]]): a relic beside
  * the standard [[it.evadid.workbook.interactions.gpt.LlmChatScaffolder]], to be unified
  * with it in a design of its own. It reads the answer's unit-test results from the recorded gradings
  * ([[DemoTutorScaffolder.outcome]]) and composes its hint with [[BlockFeedbackService]], asking the LLM through
  * [[LlmHintLoop]]. A hint keeps the LLM's answer it shows, nothing of the prompt, which holds the hidden tests.
  */
final class DemoTutorScaffolder(initProgram: ProgrammingState, graders: Seq[ProgrammingTestGrader], task: LanguageMapContentId)
  extends WorkbookInteractionScaffolder[ProgrammingState, AdditionalProgrammingTestInfo, AdditionalInfoLlmScaffolding] {

  def persistedName: String = DemoTutorScaffolder.kind.persistedName

  // Programs hold runtime definitions: identified by their saved JSON, graders by their keys.
  override protected def identityContent: ujson.Value = ujson.Obj("type" -> persistedName,
    "initProgram" -> upickle.default.writeJs(initProgram), "graders" -> ujson.Arr.from(graders.map(_.key)),
    "task" -> upickle.default.writeJs(task))

  override def scaffoldingEntity: FeedbackEntity = FeedbackEntity.LlmEntity

  override def handleFeedbackGeneration(currentState: ProgrammingState, request: HintRequest,
      evidence: ScaffoldingEvidence.Reader[ProgrammingState, AdditionalProgrammingTestInfo, AdditionalInfoLlmScaffolding],
      contextInformation: ExecutionContextInformation): Future[Hint[AdditionalInfoLlmScaffolding]] =
    contextInformation.languageTexts match {
      case None => Future.failed(SerializedException.failed(FailureCause.Unavailable, "The demo tutor needs the language-map texts."))
      case Some(languageTexts) =>
        given ExecutionContext = contextInformation.futureExecutionContext

        languageTexts.currentValueOrWaitForUpdate.flatMap { texts =>
          val recorded = evidence()
          require(recorded.latestAnswer.map(_.value).getOrElse(initProgram) == currentState, "The answer changed while preparing this hint.")
          val locale = texts.human
          val tests = DemoTutorScaffolder.unitTests(graders)
          def known(grader: ProgrammingUnitTestGrader) = BlockFeedbackPythonTest(grader.testId, grader.pythonTestCode,
            DemoTutorScaffolder.testHint(grader, texts))
          val request = BlockFeedbackRequest(task.entryKey, texts.contentOption(task).map(_.asString).getOrElse(""),
            DemoTutorScaffolder.pythonSource(currentState), locale, DemoTutorScaffolder.asksForScript(initProgram),
            tests.filter(_.importance != GradingImportance.HIDDEN_TEST).map(known),
            tests.filter(_.importance == GradingImportance.HIDDEN_TEST).map(known))
          val outcome = DemoTutorScaffolder.outcome(currentState, recorded.gradings, tests, texts)
          BlockFeedbackService.generateFeedback(request, outcome, LlmHintLoop.run(_, contextInformation)).map { tutor =>
            val text = tutor.feedback.displayHints.map(_.trim).filter(_.nonEmpty).distinct.mkString("\n\n")
            Hint(LanguageMap.mapBasedLanguageMap(Map(locale -> text)),
              if tutor.aiHint.isDefined then FeedbackEntity.LlmEntity else FeedbackEntity.SystemEntity,
              tutor.aiHint.map(answer => AdditionalInfoLlmScaffolding(MessengerModel(List(Message(answer, MessengerModel.pAgent))))))
          }
        }
    }
}

object DemoTutorScaffolder {
  val kind: WorkbookInteractionScaffolder.Kind = WorkbookInteractionScaffolder.kind[DemoTutorScaffolder]("DemoTutorScaffolder")


  /** The unit tests among `graders`, in order. */
  def unitTests(graders: Seq[ProgrammingTestGrader]): Seq[ProgrammingUnitTestGrader] =
    graders.collect { case test: ProgrammingUnitTestGrader => test }.distinct

  /** The answer's Python source, as its module texts. */
  def pythonSource(state: ProgrammingState): String = ProgrammingState.readable(state) match {
    case text: ProgrammingStateTextBased => text.moduleTexts.mkString("\n\n")
    case other => other.toPythonCode
  }

  /** Whether the exercise asks for a script: its starting program defines no function. */
  def asksForScript(initProgram: ProgrammingState): Boolean =
    !pythonSource(initProgram).linesIterator.exists(_.trim.startsWith("def "))

  /** The hint of `test` in the texts' language: its public description, which hidden tests keep for the tutor alone. */
  def testHint(test: ProgrammingUnitTestGrader, texts: LanguageTexts): Option[String] =
    test.publicDescription.flatMap(texts.contentOption).map(_.asString.trim).filter(_.nonEmpty)

  /** How the unit tests `tests` ended for `state`, as `gradings` recorded them: each graded test with its ending and
    * its description in the texts' language ([[describe]]). Tests not graded for `state`, such as hidden tests before
    * the visible ones passed, are left out.
    */
  def outcome(state: ProgrammingState, gradings: Seq[GradingResult[ProgrammingState, AdditionalProgrammingTestInfo]],
      tests: Seq[ProgrammingUnitTestGrader], texts: LanguageTexts): PythonRuntimeOutcome =
    PythonRuntimeOutcome(tests.flatMap { test =>
      gradings.filter(found => found.grader == test && found.gradedState == state).maxByOption(_.time).flatMap(found =>
        found.assessment.map(assessment => PythonTestResult(test.testId, ending(assessment), describe(test, testHint(test, texts), texts))))
    })

  /** How a test ended by its assessment: the error the program stopped with before a failed comparison, as the
    * grading publishes at most one of them.
    */
  private def ending(assessment: Assessment[AdditionalProgrammingTestInfo]): TestEnding =
    if assessment.verdict == Verdict.Correct then TestEnding.Passed
    else assessment.data.flatMap(_.programFailure).map(TestEnding.Crashed(_))
      .orElse(assessment.data.flatMap(_.comparison).map(TestEnding.Mismatch(_)))
      .getOrElse(TestEnding.Failed)

  /** What `test` checks, from its assert line, with its hint where it has one, in the texts' language. */
  def describe(test: ProgrammingUnitTestGrader, hint: Option[String], texts: LanguageTexts): String = {
    def text(key: String, values: String*) = textIn(texts, key, values*)
    val AssertEq = "(?i)^assert\\s+(.+?)\\s*==\\s*(.+)$".r
    val AssertIn = "(?i)^assert\\s+(.+?)\\s+in\\s+(.+)$".r
    val AssertRaw = "(?i)^assert\\s+(.+)$".r
    val base = test.pythonTestCode.trim match {
      case AssertEq(left, right) => text("testChecksEqual", left, right)
      case AssertIn(left, right) => text("testChecksIn", left, right)
      case AssertRaw(expression) => text("testChecksTrue", expression)
      case _ => text("testChecksResult")
    }
    hint match {
      case Some(found) if found != base => text("testWithHint", base, found)
      case _ => base
    }
  }
}
