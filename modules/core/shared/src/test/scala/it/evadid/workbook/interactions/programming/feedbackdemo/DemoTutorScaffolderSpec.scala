package it.evadid.workbook.interactions.programming.feedbackdemo

import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage}
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId, MapTexts}
import it.evadid.core.datastructures.state.State
import it.evadid.core.util.logging.Logger
import it.evadid.distribution.clients.{ExecutionClient, LocalExecutionClient}
import it.evadid.distribution.command.{ExecutionCommand, ExecutionProgress}
import it.evadid.vm.state.ProgrammingState
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.worker.WorkerCommands
import it.evadid.vm.worker.WorkerCommands.{RunPythonRequest, RunPythonResult}
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.interactions.gpt.LLMCommands
import it.evadid.workbook.interactions.programming.HintScaffolding
import it.evadid.workbook.registry.Commands.given
import it.evadid.workbook.support.{OfflineController, TestExecutionContext, TestLanguageMaps}
import it.evadid.workbook.sync.UpdateImportance
import munit.FunSuite

import scala.concurrent.{ExecutionContext, Future}

/** The demo tutor reads the answer's test results from the recorded gradings and asks the LLM through the hint loop. */
class DemoTutorScaffolderSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val compared = ujson.Obj("status" -> "failed", "reason" -> "assertion",
    "comparison" -> ujson.Obj("operator" -> "Eq", "expectedLeft" -> false, "expected" -> "9", "actual" -> "1"))

  private final class Worker extends LocalExecutionClient[RunPythonRequest, RunPythonResult] {
    override def canExecuteCommand(command: ExecutionCommand): Boolean = command.name == WorkerCommands.runPython.name

    override protected def rawExecution(logger: Logger, input: RunPythonRequest, progress: ExecutionProgress): Future[RunPythonResult] =
      Future.successful(RunPythonResult(compared, Nil))
  }

  private final class Llm(answer: String) extends LocalExecutionClient[LLMCommands.MessageHistoryCompletionRequest, String] {
    val prompts = State(Vector.empty[String])

    override def canExecuteCommand(command: ExecutionCommand): Boolean = command.name == LLMCommands.messageHistoryCompletionCommand.name

    override protected def rawExecution(logger: Logger, request: LLMCommands.MessageHistoryCompletionRequest, progress: ExecutionProgress): Future[String] = {
      prompts.update(_ :+ request.history.orderedMessages.last.text)
      Future.successful(answer)
    }
  }

  private def texts(language: HumanLanguage) = TestLanguageMaps.texts(State(language))(id =>
    Some(LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(German -> MapTexts.text(German)(id).asString, English -> MapTexts.text(English)(id).asString))))

  test("every demo exercise uses the tutor, and its texts are in the language map in German and English") {
    FeedbackDemoExercises.all.foreach { exercise =>
      assertEquals(exercise.graders.hints, HintScaffolding.DemoTutor)
      val ids = Seq(FeedbackDemoExercises.title(exercise)) ++ exercise.instructionText ++
        DemoTutorScaffolder.unitTests(exercise.graders.availableGraders).flatMap(_.publicDescription)
      for id <- ids; language <- Seq(German, English) do
        assertNotEquals(MapTexts.text(language)(id).asString, id.fullId, s"$id in $language")
    }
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
    val llm = new Llm(answer)
    val context = TestExecutionContext(ExecutionClient(List(new Worker, llm)), languageTexts = Some(texts(English)))
    val controller = OfflineController.of(context, exercise)
    controller.setStateFromUserInteraction(exercise, exercise.initProgram, UpdateImportance.MAJOR)
    val control = controller.feedback(exercise)
    control.getOrCalculateGrading(forceGrading = true).flatMap(_ => control.getOrCalculateScaffolding(exercise.scaffoldingElements.head.reference)).map { record =>
      val hint = record.outcome.arrived.getOrElse(fail(s"no hint: $record"))
      val prompt = llm.prompts.now().head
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
