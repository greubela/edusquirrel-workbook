package it.evadid.workbook.interactions.programming

import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeTarget
import it.evadid.workbook.abstractions.scaffolding.HintRequest

import it.evadid.workbook.abstractions.grading.Assessment

import it.evadid.vm.execution.{ProgramEntry, ProgramValue}

import it.evadid.workbook.registry.Commands.given
import it.evadid.workbook.support.TestLanguageMaps
import it.evadid.vm.execution.unittest.ProgrammingTestInvocation
import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.workbook.abstractions.{ElementId, FeedbackEntity, InteractionEditorLabel}
import it.evadid.core.datastructures.language.{HumanAndProgrammingLanguage, LanguageSelection}

import it.evadid.workbook.support.OfflineController
import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage, Java, Python}
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId}
import it.evadid.core.datastructures.state.State
import it.evadid.distribution.clients.{ExecutionClient, LocalExecutionClient}
import it.evadid.distribution.command.{ExecutionCommand, ExecutionProgress}
import it.evadid.workbook.interactions.gpt.LLMCommands
import it.evadid.workbook.interactions.gpt.LlmConfiguration
import it.evadid.core.util.logging.Logger
import it.evadid.workbook.abstractions.FeedbackEntity.{SystemEntity, TestEntity}
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.abstractions.grading.{GradingResult, Verdict}
import it.evadid.workbook.abstractions.grading.GradingImportance.HIDDEN_TEST
import it.evadid.workbook.abstractions.scaffolding.Hint
import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackRecord}
import it.evadid.workbook.abstractions.InteractionFormat.ProgrammingExerciseFormat
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.{ProgrammingUnitTestGrader}
import it.evadid.vm.state.*
import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.sync.{SyncConnection, UpdateImportance}
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.workbook.support.TestExecutionContext
import java.time.Instant
import munit.FunSuite
import scala.concurrent.{ExecutionContext, Future, Promise}
import it.evadid.vm.execution.turtle.TurtleCommand
import java.util.UUID

/** A hint request for a Java exercise reaches the LLM backend as one well-formed feedback command. */
class ProgrammingHintScaffolderSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val task = LanguageMapContentId("exercise/sum/task")
  private val source =
    """public class Main {
      |  static int sum(int a, int b) {
      |    return a - b;
      |  }
      |
      |  public static void main(String[] args) {
      |  }
      |}""".stripMargin
  private val reply = """{"hints":[{"text":"What does `sum` return when a is smaller than b?","evidenceIds":["source-3","task"]}]}"""

  /** The LLM backend double: requests arrive through the real command codec; each answer is the next reply. */
  private class LlmBackend(replies: String*) extends LocalExecutionClient[LLMCommands.MessageHistoryCompletionRequest, String] {
    val received = State(Vector.empty[LLMCommands.MessageHistoryCompletionRequest])
    private val remaining = State(replies.toList)

    override def canExecuteCommand(command: ExecutionCommand): Boolean = command.name == LLMCommands.messageHistoryCompletionCommand.name

    override protected def rawExecution(logger: Logger, request: LLMCommands.MessageHistoryCompletionRequest, progress: ExecutionProgress): Future[String] = {
      received.update(_ :+ request)
      val answer = remaining.now().headOption.getOrElse("")
      remaining.update(_.drop(1))
      Future.successful(answer)
    }

    def requests: Vector[LLMCommands.MessageHistoryCompletionRequest] = received.now()

    def prompts: Vector[ujson.Value] = requests.map(request => ujson.read(request.history.orderedMessages.last.text))
  }

  /** The control records a hint that could not be written as failed for the answer, with the reason. */
  private def rejected(result: FeedbackRecord[?]): Boolean =
    result.outcome match {
      case FeedbackOutcome.Failed(failure, _) => failure.detail.contains("does not match the expected format")
      case _ => false
    }

  /** The hint a record holds. */
  private def hintOf[SA](result: FeedbackRecord[Hint[SA]]): Hint[SA] =
    result.outcome.arrived.getOrElse(fail(s"no hint was written: $result"))

  private val taskTexts = Map[HumanLanguage, String](
    German -> "Gib die Summe zweier positiver Zahlen zurück.", English -> "Return the sum of two positive integers.")

  /** The task's `texts` and the German messages without a hint. */
  private def maps(texts: Map[HumanLanguage, String])(id: LanguageMapContentId): Option[LanguageMap[HumanLanguage]] =
    if id == task then Some(LanguageMap.mapBasedLanguageMap(texts))
    else noHintTexts.collectFirst { case (key, text) if id == InteractionEditorLabel.ProgrammingEditor(key) =>
      LanguageMap.mapBasedLanguageMap(Map[HumanLanguage, String](German -> text))
    }

  private def resolver(language: HumanLanguage, texts: Map[HumanLanguage, String] = taskTexts) =
    TestLanguageMaps.texts(State[HumanLanguage](language))(maps(texts))

  private val noChange = "Zu diesem Stand habe ich keinen weiteren Hinweis."
  private val allPassed = "Deine Lösung besteht bereits alle Prüfungen."
  private val drawingDiffers = "Deine Zeichnung stimmt noch nicht mit der Vorlage überein."
  private val noHintTexts = Map("HintNoChange" -> noChange, "HintAllChecksPassed" -> allPassed, "HintDrawingDiffers" -> drawingDiffers)

  private def shown(text: String) = LanguageMap.mapBasedLanguageMap(Map[HumanLanguage, String](German -> text))

  /** A Java exercise holding `answer` in an offline controller of its own. */
  private final case class Answered(element: ProgrammingExercise, answers: InteractionController) {
    def grader = element.gradingElements.head

    def evidence(state: ProgrammingState) = answers.feedback(element).evidenceFor(state)

    def addGrading(result: GradingResult[ProgrammingState, InteractionFormat.Grading[ProgrammingExerciseFormat.type]]): Unit =
      answers.updateHistory(element)(_.addGrading(result))

    def hint(execution: ExecutionContextInformation) = {
      answers.connect(SyncConnection.offline.copy(execution = execution))
      answers.feedback(element).getOrCalculateScaffolding(element.scaffoldingElements.head.reference)
    }
  }

  private def exercise(answer: ProgrammingState, tests: Boolean = false): Answered = {
    val element = ProgrammingExercise.java(ElementId(s"java-${UUID.randomUUID()}"), graders = ProgrammingGraders(Option.when(tests)(ProgrammingUnitTestGrader(ProgrammingUnitTestGrader.SampleTestId, "assert sum(1, 2) == 3")).toSeq, Some(task)))
    val answers = OfflineController.of(element)
    answers.setStateFromUserInteraction(element, answer, UpdateImportance.MAJOR)
    Answered(element, answers)
  }

  private def context(backend: ExecutionClient, language: HumanLanguage = German, configuration: Option[LlmConfiguration] = None,
      texts: Map[HumanLanguage, String] = taskTexts) =
    TestExecutionContext(backend, languageTexts = Some(resolver(language, texts)), llmConfiguration = configuration)

  test("a Java hint sends one feedback command whose prompt holds the task, the editor, the template, numbered source lines and no checks") {
    val backend = new LlmBackend(reply)
    val element = exercise(ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries))
    val configuration = Some(LlmConfiguration("https://llm.example/chat", "tutor-model", Some("session-key")))
    element.hint(context(backend, configuration = configuration)).map { result =>
      assertEquals(backend.requests.size, 1)
      val request = backend.requests.head
      assertEquals(request.llmConfiguration, configuration, "the session's own model configuration is forwarded")
      assert(request.systemPrompt.contains("\"evidenceIds\"") && request.systemPrompt.contains("{\"hints\":[]}"))
      assert(request.systemPrompt.contains("A recorded check applies only to its tested inputs."))
      val prompt = backend.prompts.head
      assertEquals(prompt("feedbackLanguage").str, German.name)
      assertEquals(prompt("task"), ujson.Obj("id" -> "task", "text" -> "Gib die Summe zweier positiver Zahlen zurück."))
      assertEquals(prompt("source")("language").str, Java.name)
      assertEquals(prompt("source")("code").str, source)
      val lines = prompt("source")("lines").arr.map(line => line("id").str -> line("text").str).toList
      assertEquals(lines.map(_._1), List("source-1", "source-2", "source-3", "source-4", "source-6", "source-7", "source-8"),
        "blank lines get no id; ids keep the editor's line numbers")
      assertEquals(lines.find(_._1 == "source-3").map(_._2), Some("    return a - b;"))
      assertEquals(prompt("checks").arr.toList, Nil)
      assertEquals(prompt("editorLanguage").str, Java.name)
      assertEquals(prompt("template")("language").str, Java.name, "the starting program is sent beside the answer")
      assertEquals(prompt.obj.keySet.toSet, Set("feedbackLanguage", "editorLanguage", "task", "template", "source", "checks"))

      assertEquals(hintOf(result).text, (LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(
        German -> "What does sum return when a is smaller than b?"))), "identifier backticks are removed")
      val accepted = ujson.read(hintOf(result).data.get.completeHistory.messages.head.text)
      assertEquals(accepted("hints")(0)("evidenceIds").arr.map(_.str).toList, List("source-3", "task"))
    }
  }

  test("a sample solution goes to the model in the answer's language, with the instruction never to reveal it") {
    val backend = new LlmBackend(reply)
    val solution = ProgrammingState.fromRaw("def sum(a, b):\n    return a + b\n", Python, KnownDependencies.libraries)
    val element = ProgrammingExercise.java(ElementId(s"java-${UUID.randomUUID()}"), graders = ProgrammingGraders(hintTask = Some(task),
      sampleSolution = Some(solution)))
    val answers = OfflineController.of(element)
    answers.setStateFromUserInteraction(element, ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries), UpdateImportance.MAJOR)
    Answered(element, answers).hint(context(backend)).map { _ =>
      val sent = backend.prompts.head("referenceSolution")
      assertEquals(sent("language").str, Java.name, "compared like with like: the answer is Java")
      assert(sent("code").str.contains("a + b"), sent("code").str)
      assert(backend.requests.head.systemPrompt.contains("Never reveal"))
      val written = upickle.default.read[ProgrammingGraders](upickle.default.write(element.graders))
      assertEquals(written.sampleSolution.map(_.toBeExpression), Some(solution.toBeExpression))
    }
  }

  test("the stored hint is reused for the same answer without a second command") {
    val backend = new LlmBackend(reply)
    val element = exercise(ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries))
    val ctx = context(backend)
    for {
      first <- element.hint(ctx)
      second <- element.hint(ctx)
    } yield {
      assertEquals(second, first)
      assertEquals(backend.requests.size, 1)
    }
  }

  test("the task falls back to English, and structured Java and Python answers are sent as their source text") {
    val backend = new LlmBackend(reply.replace("source-3", "source-1"), reply.replace("source-3", "source-1"))
    val structured = ProgrammingStateTextBased.fromRaw(source, Java, KnownDependencies.libraries)
    val python = ProgrammingState.fromRaw("def total(a, b):\n    return a - b\n", Python, KnownDependencies.libraries)
    val englishOnly = Map[HumanLanguage, String](English -> "Return the sum.")
    for {
      _ <- exercise(structured).hint(context(backend, texts = englishOnly))
      _ <- exercise(python).hint(context(backend, texts = englishOnly))
    } yield {
      val prompts = backend.prompts
      assertEquals(prompts.map(_("task")("text").str), Vector("Return the sum.", "Return the sum."))
      assertEquals(prompts.map(_("feedbackLanguage").str), Vector(German.name, German.name), "the learner's language stays the feedback language")
      assertEquals(prompts(0)("source")("code").str, structured.toString)
      assertEquals(prompts(1)("source")("language").str, Python.name)
      assertEquals(prompts(1)("source")("code").str, "def total(a, b):\n    return a - b")
    }
  }

  test("public check results are part of the prompt and may be cited") {
    val backend = new LlmBackend("""{"hints":[{"text":"Which result does check one report for this method?","evidenceIds":["check-1"]}]}""")
    val answer = ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries)
    val element = exercise(answer, tests = true)
    element.addGrading(GradingResult.completed(element.grader, answer, Assessment(Verdict.Incorrect)))
    element.hint(context(backend, language = English)).map { result =>
      val checks = backend.prompts.head("checks").arr.toList
      assertEquals(checks, List(ujson.Obj("id" -> "check-1", "required" -> true, "status" -> "incorrect")))
      assertEquals(hintOf(result).text, (LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(
        English -> "Which result does check one report for this method?"))))
    }
  }

  test("a passing public requirement skips the model and says so; an ungraded answer may receive no hint") {
    val backend = new LlmBackend("""{"hints":[]}""")
    val answer = ProgrammingState.fromRaw("def total(a, b):\n    return a + b", Python, KnownDependencies.libraries)
    val graded = exercise(answer, tests = true)
    graded.addGrading(GradingResult.completed(graded.grader, answer, Assessment(Verdict.Correct)))
    for {
      passed <- graded.hint(context(backend))
      _ = assertEquals(backend.requests.size, 0)
      noEvidence <- exercise(answer).hint(context(backend))
    } yield {
      assertEquals(backend.requests.size, 1)
      assertEquals(hintOf(passed).text, shown(allPassed))
      assertEquals(hintOf(noEvidence).text, shown(noChange))
      assertEquals(hintOf(passed).author, FeedbackEntity.TestEntity)
      assertEquals(hintOf(noEvidence).author, FeedbackEntity.SystemEntity)
    }
  }

  private val publicCheck = ProgrammingUnitTestGrader("sum-public", "assert sum(1, 2) == 3")
  private val hiddenCheck = ProgrammingUnitTestGrader("sum-private", "assert sum(8021, 2) == 8023", HIDDEN_TEST,
    publishInvocationArguments = true)

  private def exerciseWithHidden(checks: List[ProgrammingUnitTestGrader] = List(publicCheck, hiddenCheck)): Answered = {
    val element = ProgrammingExercise.java(ElementId(s"hidden-${UUID.randomUUID()}"), initProgram = ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries), graders = ProgrammingGraders(checks, Some(task)))
    val answers = OfflineController.of(element)
    answers.setStateFromUserInteraction(element, element.defaultValue, UpdateImportance.MAJOR)
    Answered(element, answers)
  }

  test("a partially correct public check shares its call while passing and hidden checks keep theirs private") {
    val partial = publicCheck.copy(publishInvocationArguments = true)
    val passed = partial.copy(testId = "sum-passed")
    val exercise = exerciseWithHidden(List(partial, passed, hiddenCheck))
    val answer = exercise.element.defaultValue

    def result(grader: ProgrammingUnitTestGrader, verdict: Verdict, argument: String) = {
      val call = ProgrammingTestInvocation(ProgramEntry.call("sum", ProgramValue.Integer(BigInt(argument))))
      GradingResult.completed(grader, answer, Assessment(verdict, None, Some(AdditionalProgrammingTestInfo(
        LanguageMap.mapBasedLanguageMap(Map.empty[HumanLanguage, String]), testInvocation = Some(call)))))
    }

    val backend = new LlmBackend("""{"hints":[]}""")
    val ctx = context(backend)
    List(result(partial, Verdict.PartiallyCorrect, "1"), result(passed, Verdict.Correct, "2"),
      result(hiddenCheck, Verdict.PartiallyCorrect, "8021")).foreach(exercise.addGrading)
    exercise.element.scaffoldingElements.head.handleFeedbackGeneration(answer, HintRequest.OfAnswer, exercise.evidence(answer), ctx).map { _ =>
      val checks = backend.prompts.head("checks").arr.toList
      assertEquals(checks.map(_("status").str), List("partially-correct", "correct"))
      assertEquals(checks.head("testCall"), ujson.Obj("method" -> "sum",
        "arguments" -> ujson.Arr(ujson.Obj("type" -> "integer", "value" -> "1"))))
      assert(!checks.last.obj.contains("testCall"))
      assert(!backend.requests.head.history.orderedMessages.last.text.contains("8021"))
    }
  }

  test("the local fallback needs passing hidden checks for the current answer and does not expose them") {
    val answer = ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries)
    val older = ProgrammingState.fromRaw(source + "\n// another answer", Java, KnownDependencies.libraries)
    val privateInfo = AdditionalProgrammingTestInfo(LanguageMap.mapBasedLanguageMap(Map[HumanLanguage, String](
      English -> "Internal grading note")), testInvocation = Some(ProgrammingTestInvocation(ProgramEntry.call("sum",
      ProgramValue.Integer(8021)))))
    val failing = GradingResult.completed(hiddenCheck, answer, Assessment(Verdict.Incorrect, None, Some(privateInfo)))
    val cases = List(None -> false, Some(failing) -> false, Some(GradingResult.completed(hiddenCheck, older, Assessment(Verdict.Correct))) -> false,
      Some(GradingResult.completed(hiddenCheck, answer, Assessment(Verdict.Correct))) -> true)
    Future.traverse(cases) { (hidden, solved) =>
      val element = exerciseWithHidden()
      val backend = new LlmBackend("""{"hints":[]}""")
      val ctx = context(backend)
      (List(GradingResult.completed(publicCheck, answer, Assessment(Verdict.Correct))) ++ hidden.toList).foreach(element.addGrading)
      element.element.scaffoldingElements.head.handleFeedbackGeneration(answer, HintRequest.OfAnswer, element.evidence(answer), ctx).map { result =>
        assertEquals(result.author, if solved then TestEntity else SystemEntity)
        assertEquals(backend.requests.size, if solved then 0 else 1)
        backend.requests.foreach { request =>
          assertEquals(ujson.read(request.history.orderedMessages.last.text)("checks").arr.toList,
            List(ujson.Obj("id" -> "check-1", "required" -> true, "status" -> "correct")))
          assert(!request.history.orderedMessages.last.text.contains("sum-private"))
          assert(!request.history.orderedMessages.last.text.contains("Internal grading note"))
          assert(!request.history.orderedMessages.last.text.contains("8021"))
        }
      }
    }.map(_ => ())
  }

  test("the local fallback rechecks results before returning its message") {
    val element = exerciseWithHidden()
    val answer = ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries)
    val backend = new LlmBackend()
    val hiddenPassed = GradingResult.completed(hiddenCheck, answer, Assessment(Verdict.Correct))
    // The results change while the fallback message is looked up.
    val changing = TestLanguageMaps.texts(State[HumanLanguage](German)) { id =>
      if id == InteractionEditorLabel.ProgrammingEditor("HintAllChecksPassed") then {
        element.addGrading(GradingResult.completed(hiddenCheck, answer, Assessment(Verdict.Incorrect), hiddenPassed.time.get.plusSeconds(1)))
        Some(LanguageMap.mapBasedLanguageMap(Map[HumanLanguage, String](German -> "Kein Hinweis.")))
      } else maps(taskTexts)(id)
    }
    val ctx = TestExecutionContext(backend, languageTexts = Some(changing))
    element.addGrading(GradingResult.completed(publicCheck, answer, Assessment(Verdict.Correct)))
    element.addGrading(hiddenPassed)
    val hint = element.element.scaffoldingElements.head.handleFeedbackGeneration(answer, HintRequest.OfAnswer, element.evidence(answer), ctx)
    for {
      error <- hint.failed
    } yield {
      assertEquals(error.getMessage, "requirement failed: The answer or check results changed while preparing this hint.")
      assertEquals(backend.requests.size, 0)
    }
  }

  test("a hint can explain a public mismatch without asking a question") {
    val backend = new LlmBackend("""{"hints":[{"text":"Trace the two arguments through the return expression.","evidenceIds":["check-1","source-3"]}]}""")
    val answer = ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries)
    val element = exercise(answer, tests = true)
    val feedback = LanguageMap.mapBasedLanguageMap(Map[HumanLanguage, String](English -> "The result was negative."))
    element.addGrading(GradingResult.completed(element.grader, answer, Assessment(Verdict.Incorrect, feedback, None)))
    element.hint(context(backend, language = English)).map { result =>
      assertEquals(backend.prompts.head("checks")(0)("feedback").str, "The result was negative.")
      assertEquals(hintOf(result).text, (
        LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(English -> "Trace the two arguments through the return expression."))))
    }
  }

  test("a check without a result is listed as unavailable and cannot be cited") {
    val backend = new LlmBackend("""{"hints":[{"text":"Why does check one fail?","evidenceIds":["check-1"]}]}""")
    exercise(ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries), tests = true).hint(context(backend)).map { result =>
      assertEquals(backend.prompts.head("checks")(0), ujson.Obj("id" -> "check-1", "required" -> true, "status" -> "unavailable"))
      assert(rejected(result), result.toString)
    }
  }

  private def hints(items: (String, String)*): String = ujson.write(ujson.Obj("hints" -> ujson.Arr.from(items.map {
    case (text, id) => ujson.Obj("text" -> text, "evidenceIds" -> ujson.Arr(id))
  })))

  test("a reply with several grounded observations displays and saves only its first hint") {
    val backend = new LlmBackend(hints("Look at the first line." -> "source-1", "Trace the return." -> "source-3", "Read the task again." -> "task"))
    exercise(ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries)).hint(context(backend)).map { result =>
      assertEquals(hintOf(result).text, (LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(German -> "Look at the first line."))))
      val saved = ujson.read(hintOf(result).data.get.completeHistory.messages.head.text)
      assertEquals(saved("hints").arr.map(_("text").str).toList, List("Look at the first line."))
    }
  }

  test("code the model quotes, such as a call of the learner's own function, is shown as plain text") {
    val program = "import turtle\n\ndef polygon(corners: int, length: int):\n    pass\n\ndef main():\n    turtle.forward(50)\n" +
      "    polygon(4, 30)\n\nmain()\n"
    val backend = new LlmBackend(hints("Was zeichnet `polygon(4, 30)`, nachdem `turtle.forward(50)` gelaufen ist?" -> "source-8"))
    exercise(ProgrammingState.fromRaw(program, Python, KnownDependencies.libraries)).hint(context(backend)).map { result =>
      assertEquals(hintOf(result).text, (LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(
        German -> "Was zeichnet polygon(4, 30), nachdem turtle.forward(50) gelaufen ist?"))))
    }
  }

  test("replies outside the hint contract are rejected") {
    val invalid = List(
      hints(Seq.fill(4)("Trace the return." -> "task") *),
      hints("Trace the return." -> "task", "Which line?" -> "source-99"),
      """{"hints":[{"text":"Which line?","evidenceIds":["source-99"]}]}""",
      """{"hints":[{"text":"Check source-3","evidenceIds":["source-3"]}]}""",
      """{"hints":[{"text":"Which line?","evidenceIds":["source-3"],"answer":"line 3"}]}""",
      """{"hints":[],"note":1}""",
      """{"hints":[{"text":"Which line?","evidenceIds":["task","task"]}]}""",
      """{"hints":[{"text":[[[["x"]]]],"evidenceIds":[]}]}""",
      """{"hints":[{"text":"","evidenceIds":["task"]}]}""",
      // A lone backtick quotes nothing.
      """{"hints":[{"text":"Which value does `sum return?","evidenceIds":["source-3"]}]}""",
      """Sure! Here is a hint: which line?""")
    Future.traverse(invalid) { raw =>
      val backend = new LlmBackend(raw)
      exercise(ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries)).hint(context(backend))
        .map(result => raw -> rejected(result))
    }.map(outcomes => assertEquals(outcomes.filterNot(_._2), Nil))
  }

  test("the prompt reports drafts the parser could not read, but not complete Python bodies") {
    val drafts = List(
      ProgrammingState.fromRaw("class A { static void f() { System.out.println(", Java, KnownDependencies.libraries) -> true,
      ProgrammingState.fromRaw("def gap(a, b):\n    return abs(a - b", Python, KnownDependencies.libraries) -> true,
      // A structured Python state completes an empty suite with `pass`.
      ProgrammingState.fromRaw("if x:\n    print(1)\nelse:\n    # unfinished", Python, KnownDependencies.libraries) -> false,
      ProgrammingState.fromRaw("if x:\nprint(1)", Python, KnownDependencies.libraries) -> false,
      ProgrammingState.fromRaw("if x:\n    # the body follows\n    print(1)", Python, KnownDependencies.libraries) -> false,
      ProgrammingState.fromRaw("x = (\n    1 + 2\n)\nprint(x)", Python, KnownDependencies.libraries) -> false,
      ProgrammingState.fromRaw("match x:\n    case 0:\n        print(0)\n    case _:\n        print(1)", Python, KnownDependencies.libraries) -> false)
    Future.traverse(drafts) { (draft, flagged) =>
      val backend = new LlmBackend(reply.replace("source-3", "source-1"))
      exercise(draft).hint(context(backend)).map { _ =>
        assertEquals(backend.requests.head.systemPrompt.contains("could not read this draft"), flagged, draft.toString)
      }
    }
  }

  test("a Snap answer is discussed as its Python form") {
    val backend = new LlmBackend(reply.replace("source-3", "source-1"))
    val snapAnswer: ProgrammingState = ProgrammingState.fromRaw("forward(10)\n", Python, KnownDependencies.libraries).toSnapStructured
    exercise(snapAnswer).hint(context(backend)).map { _ =>
      val prompt = backend.prompts.head
      assertEquals(prompt("source")("language").str, Python.name)
      assertEquals(prompt("source")("code").str, snapAnswer.toPythonCode)
    }
  }

  test("a turtle exercise with a public task offers hints; one without a task does not") {
    val backend = new LlmBackend(reply.replace("source-3", "source-1"))
    val target = it.evadid.vm.execution.turtle.TurtleGraphic(Seq.empty[TurtleCommand[Double]])
    val shape = it.evadid.workbook.interactions.programming.ProgrammingExercise.recreateTurtleShape(ElementId(s"turtle-${UUID.randomUUID()}"), ProgrammingState.fromRaw("forward(10)\n", Python, KnownDependencies.libraries), ShapeTarget.Drawing(target), instructionText = Some(task))
    assertEquals(shape.copy(elementId = ElementId("no-task"), instructionText = None, graders = shape.graders.copy(hintTask = None)).scaffoldingElements, Nil)
    OfflineController.of(context(backend), shape).feedback(shape).getOrCalculateScaffolding(shape.scaffoldingElements.head.reference).map { _ =>
      assertEquals(backend.prompts.map(_("task")("text").str), Vector("Gib die Summe zweier positiver Zahlen zurück."))
      assertEquals(backend.prompts.head("source")("code").str, "forward(10)")
    }
  }

  test("a matching drawing still allows a hint about a required method") {
    import it.evadid.vm.execution.turtle.TurtleCommand
    import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.*
    import it.evadid.vm.execution.turtle.TurtleGraphic
    val answer = ProgrammingState.fromRaw("forward(10)\n", Python, KnownDependencies.libraries)
    val shape = ProgrammingExercise.recreateTurtleShape(ElementId("hint-same-drawing"), answer, ShapeTarget.Drawing(TurtleGraphic(List(TurtleCommand.Forward(10.0)))), instructionText = Some(task))
    val backend = new LlmBackend("""{"hints":[{"text":"Compare where the drawing happens with the requested method.","evidenceIds":["source-1","task"]}]}""")
    val ctx = context(backend, language = English, texts = Map(English -> "Use a helper method to draw a line."))
    val grader = shape.gradingElements.head
    val answers = OfflineController.of(shape)
    // The unedited answer: the starting program with the exercise's libraries.
    val current = shape.defaultValue
    for {
      grade <- grader.resultFor(current, ctx)
      _ = assertEquals(grade.verdict, Some(Verdict.Correct))
      _ = answers.updateHistory(shape)(_.addGrading(grade))
      hint <- shape.scaffoldingElements.head.handleFeedbackGeneration(current, HintRequest.OfAnswer, answers.feedback(shape).evidenceFor(current), ctx)
    } yield {
      assertEquals(backend.prompts.head("checks")(0)("scope").str, "drawing")
      assertEquals(backend.prompts.head("checks")(0)("status").str, "correct")
    }
  }

  /** A square of side 50 as the target; `answer` draws in Python's turtle. */
  private def square(answer: String) = {
    import it.evadid.vm.execution.turtle.TurtleGraphic
    val side = List(TurtleCommand.Forward(50.0), TurtleCommand.Left(90.0))
    ProgrammingExercise.recreateTurtleShape(ElementId(s"square-${UUID.randomUUID()}"), ProgrammingState.fromRaw(answer, Python,
      KnownDependencies.libraries), ShapeTarget.Drawing(TurtleGraphic(List.fill(4)(side).flatten)), instructionText = Some(task))
  }

  test("a drawing that retraces lines gets the comparison, also unchecked, and a message about it when the model has no hint") {
    // Five sides: the first is drawn twice, as in a repetition that runs once too often.
    val shape = square("for i in range(5):\n    forward(50)\n    left(90)\n")
    val backend = new LlmBackend("""{"hints":[]}""")
    OfflineController.of(context(backend), shape).feedback(shape).getOrCalculateScaffolding(shape.scaffoldingElements.head.reference).map { result =>
      val check = backend.prompts.head("checks")(0)
      assertEquals(check("scope").str, "drawing")
      assertEquals(check("status").str, "partially-correct", "the drawing is compared although no check ran")
      assertEquals(check("drawingComparison")("drawnTwice").num, 1.0)
      assertEquals(check("drawingComparison")("notInTarget").num, 0.0)
      assertEquals(check("drawingComparison")("missing").num, 0.0)
      assert(backend.requests.head.systemPrompt.contains("drawnTwice"))
      assertEquals(hintOf(result).text, shown(drawingDiffers))
    }
  }

  test("a matching drawing without a hint from the model says that all checks pass") {
    val shape = square("for i in range(4):\n    forward(50)\n    left(90)\n")
    val backend = new LlmBackend("""{"hints":[]}""")
    OfflineController.of(context(backend), shape).feedback(shape).getOrCalculateScaffolding(shape.scaffoldingElements.head.reference).map { result =>
      assertEquals(backend.requests.size, 1, "a matching drawing still asks the model about the required approach")
      assertEquals(backend.prompts.head("checks")(0)("status").str, "correct")
      assertEquals(hintOf(result).text, shown(allPassed))
    }
  }

  test("hints need the texts, an LLM client, the current answer, a task and a short source; otherwise no command is sent") {
    val backend = new LlmBackend(reply)
    val answer = ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries)
    val long = ProgrammingState.fromRaw((1 to 401).map(i => s"int v$i = $i;").mkString("\n"), Java, KnownDependencies.libraries)

    def refusal(answered: Answered, state: ProgrammingState, execution: ExecutionContextInformation): Future[String] =
      answered.element.scaffoldingElements.head.handleFeedbackGeneration(state, HintRequest.OfAnswer, answered.evidence(state), execution).failed.map(_.getMessage)

    val java = exercise(answer)
    for {
      noResolver <- refusal(java, answer, TestExecutionContext(backend))
      noClient <- refusal(java, answer, TestExecutionContext(languageTexts = Some(resolver(German))))
      changed <- refusal(java, ProgrammingState.fromRaw("Turtle.forward(99);", Java, KnownDependencies.libraries), context(backend))
      noTask <- refusal(java, answer, context(backend, texts = Map.empty))
      tooLong <- refusal(exercise(long), long, context(backend))
    } yield {
      assert(noResolver.contains("language-map texts"), noResolver)
      assert(noClient.contains("no handler for command feedback-llm-request"), noClient)
      assert(changed.contains("answer changed"), changed)
      assert(noTask.contains("instructions are missing"), noTask)
      assert(tooLong.contains("too many lines"), tooLong)
      assertEquals(backend.requests, Vector.empty[LLMCommands.MessageHistoryCompletionRequest])
    }
  }

  test("a hint is not accepted when the answer changed while the request was running") {
    val element = ProgrammingExercise.java(ElementId("java-changing"), graders = ProgrammingGraders(Seq.empty, Some(task)))
    val answers = OfflineController.of(element)
    answers.setStateFromUserInteraction(element, ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries), UpdateImportance.MAJOR,
      timestamp = Instant.now().minusSeconds(1))
    val backend = new LlmBackend(reply) {
      override protected def rawExecution(logger: Logger, request: LLMCommands.MessageHistoryCompletionRequest, progress: ExecutionProgress): Future[String] = {
        answers.setStateFromUserInteraction(element, ProgrammingState.fromRaw(source + "\n// edited", Java, KnownDependencies.libraries),
          UpdateImportance.MAJOR)
        super.rawExecution(logger, request, progress)
      }
    }
    element.scaffoldingElements.head.handleFeedbackGeneration(ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries), HintRequest.OfAnswer, answers.feedback(element).evidenceFor(ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries)), context(backend)).failed.map { error =>
      assertEquals(backend.requests.size, 1)
      assert(error.getMessage.contains("changed"), error.getMessage)
    }
  }
}
