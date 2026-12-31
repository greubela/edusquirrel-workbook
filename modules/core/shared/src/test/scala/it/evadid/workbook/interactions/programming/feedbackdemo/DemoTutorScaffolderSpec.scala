package it.evadid.workbook.interactions.programming.feedbackdemo

import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage}
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId, MapTexts}
import it.evadid.core.datastructures.state.State
import it.evadid.distribution.clients.{ExecutionClient, ScriptedClient}
import it.evadid.vm.state.ProgrammingState
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.worker.WorkerCommands
import it.evadid.vm.worker.WorkerCommands.RunPythonResult
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.interactions.gpt.LLMCommands
import it.evadid.workbook.interactions.programming.HintScaffolding
import it.evadid.workbook.registry.Commands.given
import it.evadid.workbook.support.{OfflineController, TestExecutionContext, TestLanguageMaps}
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.vm.execution.unittest.{AssertionComparison, ComparisonOperator}
import it.evadid.workbook.interactions.programming.feedbackdemo.BlockFeedbackTestResultFormatter.ExpectedActual
import it.evadid.workbook.interactions.programming.feedbackdemo.model.{PythonTestResult, TestEnding}
import munit.FunSuite

import scala.concurrent.{ExecutionContext, Future}

/** The demo tutor reads the answer's test results from the recorded gradings and asks the LLM through the hint loop. */
class DemoTutorScaffolderSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val compared = ujson.Obj("status" -> "failed", "reason" -> "assertion",
    "comparison" -> ujson.Obj("operator" -> "Eq", "expectedLeft" -> false, "expected" -> "9", "actual" -> "1"))

  private def worker = ScriptedClient(WorkerCommands.runPython)(_ => Future.successful(RunPythonResult(compared, Nil)))

  private def texts(language: HumanLanguage) = TestLanguageMaps.texts(State(language))(id =>
    Some(LanguageMap.tabulate[HumanLanguage](Map(German -> MapTexts.text(German)(id), English -> MapTexts.text(English)(id)))))

  test("every demo exercise uses the tutor, and its texts are in the language map in German and English") {
    FeedbackDemoExercises.all.foreach { exercise =>
      assertEquals(exercise.graders.hints, HintScaffolding.DemoTutor)
      val ids = Seq(FeedbackDemoExercises.title(exercise)) ++ exercise.instructionText ++
        DemoTutorScaffolder.unitTests(exercise.graders.availableGraders).flatMap(_.publicDescription)
      for id <- ids; language <- Seq(German, English) do
        assertNotEquals(MapTexts.text(language)(id).asString, id.fullId, s"$id in $language")
    }
    val pageTexts = Seq("testExpected", "testActual", "testRunsWithoutError", "testContains", "testNotContains",
      "testChecksEqual", "testChecksIn", "testChecksTrue", "testChecksResult", "testWithHint").map(FeedbackDemoExercises.text)
    for id <- pageTexts; language <- Seq(German, English) do
      assertNotEquals(MapTexts.text(language)(id).asString, id.fullId, s"$id in $language")
  }

  test("a failed test shows its compared values in their direction, or its error's headline, from its typed ending") {
    val german = texts(German).now().getOrElse(fail("The texts follow the language at once."))
    def text(key: String, values: String*) = FeedbackDemoExercises.textIn(german, key, values*)
    def shown(ending: TestEnding) = BlockFeedbackTestResultFormatter.expectedActual(PythonTestResult("case", ending, ""), german)
    def compared(operator: ComparisonOperator, expectedLeft: Boolean = false) =
      TestEnding.Mismatch(AssertionComparison(operator, "9", "1", expectedLeft))
    assertEquals(shown(compared(ComparisonOperator.Eq)), Some(ExpectedActual(text("testExpected"), "9", text("testActual"), "1")))
    assertEquals(shown(compared(ComparisonOperator.Lt, expectedLeft = true)).map(_.expected), Some("> 9"))
    assertEquals(shown(compared(ComparisonOperator.In, expectedLeft = true)).map(_.expected), Some(text("testContains", "9")))
    assertEquals(PythonTestResult("case", compared(ComparisonOperator.Lt, expectedLeft = true), "").expectedAndObserved,
      Some("> 9" -> "1"), "the LLM reads the same direction")
    val crash = "Traceback (most recent call last):\n  File \"main.py\", line 3, in f\nZeroDivisionError: division by zero"
    assertEquals(shown(TestEnding.Crashed(crash)).map(_.actual), Some("ZeroDivisionError: division by zero"))
    assertEquals(shown(TestEnding.Passed), None)
    assertEquals(shown(TestEnding.Failed), None)
    val test = DemoTutorScaffolder.unitTests(FeedbackDemoExercises.maxInList.graders.availableGraders).head
    val described = DemoTutorScaffolder.describe(test, None, german)
    assertEquals(described, text("testChecksEqual", "max_in_list([1, 2, 3])", "3"), "the assert line fills the template")
    assertEquals(DemoTutorScaffolder.describe(test, Some("tip"), german), text("testWithHint", described, "tip"))
  }

  test("a demo exercise's tests call the functions its starting program defines") {
    val definition = """def (\w+)\(""".r
    val assertedCall = """assert (?:not )?(\w+)\(""".r
    FeedbackDemoExercises.all.foreach { exercise =>
      val defined = definition.findAllMatchIn(exercise.initProgram.toPythonCode).map(_.group(1)).toSet
      // Script exercises define nothing; their tests check the printed output with built-ins.
      if defined.nonEmpty then
        for test <- DemoTutorScaffolder.unitTests(exercise.graders.availableGraders); called <- assertedCall.findAllMatchIn(test.pythonTestCode) do
          assert(defined(called.group(1)), s"${exercise.elementId}: ${test.testId} calls ${called.group(1)}, the start defines $defined")
    }
  }

  test("a failed visible test reaches the tutor with its compared values, and the LLM's checked answer is the hint") {
    val exercise = FeedbackDemoExercises.maxInList
    val answer = "In the unordered case your loop keeps the smaller value.\n1. Look at the comparison in your loop.\n2. Trace it for [5, 1, 9, 2]."
    val llm = ScriptedClient.replies(LLMCommands.messageHistoryCompletionCommand, Right(answer))
    val context = TestExecutionContext(ExecutionClient(List(worker.client, llm.client)), languageTexts = Some(texts(English)))
    val controller = OfflineController.of(context, exercise)
    controller.setStateFromUserInteraction(exercise, exercise.initProgram, UpdateImportance.MAJOR)
    val control = controller.feedback(exercise)
    control.getOrCalculateGrading(forceGrading = true).flatMap(_ => control.getOrCalculateScaffolding(exercise.scaffoldingElements.head.reference)).map { record =>
      val hint = record.outcome.arrived.getOrElse(fail(s"no hint: $record"))
      val prompt = llm.requests.head.history.orderedMessages.last.text
      assert(prompt.contains("max_in_list"), prompt)
      assert(prompt.contains("9") && prompt.contains("1"), "the compared values reach the prompt")
      assertEquals(hint.author, FeedbackEntity.LlmEntity)
      assert(hint.text.getInLanguage(English).contains("comparison"), hint.text.getInLanguage(English))
      assertEquals(hint.data.map(_.completeHistory.messages.map(_.text)), Some(Seq(answer)), "only the shown answer is kept")
    }
  }

  test("the tutor reads a script exercise from a starting program without functions") {
    assert(DemoTutorScaffolder.asksForScript(FeedbackDemoExercises.fizzbuzz.initProgram))
    assert(!DemoTutorScaffolder.asksForScript(ProgrammingState.fromRaw("def f():\n    pass\n", Python)))
  }
}
