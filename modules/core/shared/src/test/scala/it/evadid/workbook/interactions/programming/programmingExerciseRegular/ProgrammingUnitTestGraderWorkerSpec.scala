package it.evadid.workbook.interactions.programming.programmingExerciseRegular

import it.evadid.workbook.abstractions.scaffolding.HintRequest

import it.evadid.workbook.abstractions.ElementId

import it.evadid.vm.execution.ProgramEntry

import it.evadid.workbook.registry.Commands.given
import it.evadid.workbook.support.TestLanguageMaps
import it.evadid.workbook.interactions.programming.{ProgrammingExercise, ProgrammingGraders}

import it.evadid.core.datastructures.language.{HumanAndProgrammingLanguage, LanguageSelection}

import it.evadid.workbook.support.OfflineController
import it.evadid.workbook.sync.UpdateImportance

import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage, Java, Python}
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId}
import it.evadid.core.datastructures.state.State
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.distribution.clients.{ExecutionClient, LocalExecutionClient}
import it.evadid.distribution.command.{ExecutionCommand, ExecutionProgress}
import it.evadid.workbook.interactions.gpt.LLMCommands
import it.evadid.vm.worker.WorkerCommands
import it.evadid.vm.worker.WorkerCommands.{RunPythonRequest, RunPythonResult}
import it.evadid.core.util.logging.Logger
import it.evadid.workbook.abstractions.grading.{GradingImportance, Verdict}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest}
import it.evadid.workbook.abstractions.feedback.FeedbackRecordSyntax.*
import it.evadid.vm.execution.unittest.BeTestResult
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.workbook.support.TestExecutionContext
import munit.FunSuite
import upickle.default.{read, write}

import scala.concurrent.{ExecutionContext, Future}

class ProgrammingUnitTestGraderWorkerSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val description = LanguageMapContentId("test/checkDescription")
  private val answer = ProgrammingState.fromRaw("def area(w, h):\n    return w * h\n", Python)

  private final class Worker(report: ujson.Value) extends LocalExecutionClient[RunPythonRequest, RunPythonResult] {
    val requests = State(Vector.empty[RunPythonRequest])

    override def canExecuteCommand(command: ExecutionCommand): Boolean = command.name == WorkerCommands.runPython.name

    override protected def rawExecution(logger: Logger, input: RunPythonRequest, progress: ExecutionProgress): Future[RunPythonResult] = {
      requests.update(_ :+ input)
      Future.successful(RunPythonResult(report, Nil))
    }
  }

  private def report(status: String, reason: String, extra: (String, ujson.Value)*): ujson.Value =
    ujson.Obj.from(Seq("status" -> ujson.Str(status), "reason" -> ujson.Str(reason)) ++ extra)

  private val resolver = TestLanguageMaps.texts(State[HumanLanguage](English))(_ =>
    Some(LanguageMap.mapBasedLanguageMap(Map(English -> "Checks the area.", German -> "Prüft die Fläche."))))

  test("worker outcomes become correct, incorrect and test-error grades") {
    val grader = ProgrammingUnitTestGrader("area", "assert area(2, 3) == 6")
    for {
      passed <- grader.gradeState(answer, new Worker(report("passed", "")))
      failed <- grader.gradeState(answer, new Worker(report("failed", "assertion")))
      error <- grader.gradeState(answer, new Worker(report("error", "invalid-tests"))).failed
    } yield {
      assertEquals(passed.verdict, Verdict.Correct)
      assertEquals(passed.data, None)
      assertEquals(failed.verdict, Verdict.Incorrect)
      assert(error.getMessage.contains("definition is invalid"), error.getMessage)
    }
  }

  test("each test runs as an annotation of the graded answer, which its grader reads and later requests of that test reuse") {
    val area = ProgrammingUnitTestGrader("area", "assert area(2, 3) == 6")
    val other = ProgrammingUnitTestGrader("other", "assert area(1, 1) == 1")
    val exercise = ProgrammingExercise.java(ElementId("tested"), initProgram = answer, graders = ProgrammingGraders(Seq(area, other), None))
    assert(exercise.annotators.exists(_.format == AnnotationFormat.ProgramTestRunFormat), "the graders' annotator is the exercise's")
    val worker = new Worker(report("passed", ""))
    val controller = OfflineController.of(TestExecutionContext(worker), exercise)
    val answered = ProgrammingState.fromRaw("def area(w, h):\n    return h * w\n", Python)
    controller.setStateFromUserInteraction(exercise, answered, UpdateImportance.MAJOR)
    val control = controller.feedback(exercise)
    // The automatic grading of the change does not run the tests; the check button does.
    control.getOrCalculateGrading().flatMap(_ => control.getOrCalculateGrading(forceGrading = true)).flatMap { graded =>
      assertEquals(graded.graderResultMap.values.flatMap(_.verdict).toSet, Set(Verdict.Correct), graded.toString)
      assertEquals(worker.requests.now().size, 2, "the two tests ran side by side")
      val history = controller.currentHistory(exercise)
      for grader <- List(area, other) do
        assertEquals(history.recordedAnnotation(AnnotationFormat.ProgramTestRunFormat, answered, Some(AnnotationRequest.RunTest(grader.test)))
          .map(record => (record.ended, record.value.test)), Some((Ended.Completed, grader.test.key)))
      control.getOrCalculateAnnotation(AnnotationFormat.ProgramTestRunFormat, force = true, AnnotationRequest.RunTest(area.test))
    }.map { record =>
      assertEquals(record.value.result.map(_.result), Some(BeTestResult.Passed))
      assertEquals(worker.requests.now().size, 2, "the recorded run answers the request")
    }
  }

  test("public checks publish observations, invocations and a resolved description; hidden checks publish nothing") {
    val observation = ujson.Obj("commandCount" -> 1, "commands" -> ujson.Arr(ujson.Arr("forward", 10)))
    val invocation = ujson.Obj("target" -> ujson.Null, "arguments" -> ujson.Arr())
    val failedReport = report("failed", "assertion", "programObservation" -> observation, "testInvocation" -> invocation)
    val public = ProgrammingUnitTestGrader("area", "assert area(2, 3) == 6", GradingImportance.REQUIRED_TEST, Some(description),
      publishProgramObservation = true, publishInvocationArguments = true)
    val hidden = public.copy(importance = GradingImportance.HIDDEN_TEST)
    val worker = new Worker(failedReport)
    for {
      shown <- public.resultFor(answer, TestExecutionContext(worker, languageTexts = Some(resolver)))
      secret <- hidden.gradeState(answer, new Worker(report("failed", "assertion")), resolver)
    } yield {
      val info = shown.additionalData.get
      assertEquals(info.humanReadableTestExecutionDescription.contentIn(German).map(_.asString), Some("Prüft die Fläche."))
      assertEquals(info.programObservation.map(_.commandCount), Some(1))
      assert(info.testInvocation.nonEmpty)
      assertEquals(worker.requests.now().head.context("_eva_request")("observe_program"), ujson.Bool(true))
      assertEquals(secret.verdict, Verdict.Incorrect)
      assertEquals(secret.data, None)
    }
  }

  test("public checks publish the values a failed assert compared and the program's error; hidden checks neither") {
    val compared = ujson.Obj("operator" -> "Eq", "expectedLeft" -> false, "expected" -> "6", "actual" -> "5")
    val grader = ProgrammingUnitTestGrader("area", "assert area(2, 3) == 6")
    val hidden = grader.copy(importance = GradingImportance.HIDDEN_TEST)
    for {
      failed <- grader.gradeState(answer, new Worker(report("failed", "assertion", "comparison" -> compared)))
      secret <- hidden.gradeState(answer, new Worker(report("failed", "assertion", "comparison" -> compared)))
      raised <- grader.gradeState(answer, new Worker(report("failed", "student-runtime")))
      hiddenRaised <- hidden.gradeState(answer, new Worker(report("failed", "student-runtime")))
    } yield {
      assertEquals(failed.data.flatMap(_.comparison).map(found => (found.expected, found.actual)), Some(("6", "5")))
      assertEquals(secret.data, None)
      assertEquals(raised.verdict, Verdict.Incorrect)
      assertEquals(raised.data.flatMap(_.programFailure), Some("The program raised an error."))
      assertEquals(hiddenRaised.data, None)
    }
  }

  test("graders round-trip through their strict codec and reject unknown or malformed settings") {
    val grader = ProgrammingUnitTestGrader("area", "assert True", GradingImportance.OPTIONAL_TEST, Some(description),
      publishProgramObservation = true, publishInvocationArguments = true, publishCommandComparison = true)
    assertEquals(read[ProgrammingUnitTestGrader](write(grader)), grader)
    val tagged = ujson.read(write(grader))
    tagged("$type") = "ProgrammingUnitTestGrader"
    assertEquals(read[ProgrammingUnitTestGrader](tagged), grader)
    intercept[Exception](read[ProgrammingUnitTestGrader]("""{"testId":"a","pythonTestCode":"x","$type":"Other"}"""))
    intercept[Exception](read[ProgrammingUnitTestGrader]("""{"testId":"a","pythonTestCode":"x","surprise":1}"""))
    intercept[Exception](read[ProgrammingUnitTestGrader]("""{"testId":"a","pythonTestCode":"x","publishProgramObservation":"yes"}"""))
    intercept[Exception](read[ProgrammingUnitTestGrader]("""{"testId":"a","pythonTestCode":"x","publishInvocationArguments":1}"""))
    intercept[Exception](read[ProgrammingUnitTestGrader]("""{"testId":"a","pythonTestCode":"x","publishCommandComparison":null}"""))
    intercept[IllegalArgumentException](ProgrammingUnitTestGrader(" a", "x"))
    intercept[IllegalArgumentException](ProgrammingUnitTestGrader("a", "x", publishCommandComparison = true))
  }

  test("drawing checks round-trip and reject incomplete worker evidence") {
    import ProgrammingUnitTestGrader.DrawingTest
    val target = TurtleGraphic(List(TurtleCommand.Forward(10.0)))
    val curve = ProgrammingUnitTestGrader("curve", "assert True", GradingImportance.HIDDEN_TEST,
      sharedProgram = true, drawingTest = Some(DrawingTest.Matches(target, true)))
    val owner = curve.copy(drawingTest = Some(DrawingTest.DrawnBy("side")))
    for grader <- List(curve, owner) do assertEquals(read[ProgrammingUnitTestGrader](write(grader)), grader)

    val line = ujson.Arr(ujson.Arr("forward", 10))
    val reports = List(
      curve -> report("passed", "", "drawing" -> line),
      curve -> report("passed", "", "drawing" -> line, "drawingWithoutRecursion" -> ujson.Arr(ujson.Arr("forward", "ten"))),
      owner -> report("passed", "", "drawing" -> line, "drawingOwnerRanges" -> ujson.Arr(ujson.Arr(0, 2))),
      owner -> report("passed", "", "drawing" -> line, "drawingOwnerRanges" -> ujson.Arr(ujson.Arr(0, 1), ujson.Arr(0, 1))))
    val source = ProgrammingState.fromRaw("forward(10)\n", Python)
    Future.traverse(reports) { (grader, payload) =>
      val worker = new Worker(payload)
      grader.gradeState(source, worker).failed.map { _ =>
        assertEquals(worker.requests.now().size, 1)
      }
    }.map(_ => ())
  }

  test("hints include the latest public check results of the current answer") {
    val grader = ProgrammingUnitTestGrader("area", """assert run_java("area", [2, 3])["commands"] == [["forward", 6]]""", publicDescription = Some(description),
      publishInvocationArguments = true)
    val exercise = ProgrammingExercise.java(ElementId("graded-hint"), initProgram = ProgrammingState.fromRaw(
      """public class Main {
        |  public static void main(String[] args) {}
        |  static void area(int width, int height) { Turtle.forward(width + height); }
        |}""".stripMargin, Java), graders = ProgrammingGraders(Seq(grader), Some(LanguageMapContentId("test/task"))))
    final class Llm extends LocalExecutionClient[LLMCommands.MessageHistoryCompletionRequest, String] {
      val prompts = State(Vector.empty[String])

      override def canExecuteCommand(command: ExecutionCommand): Boolean =
        command.name == LLMCommands.messageHistoryCompletionCommand.name

      override protected def rawExecution(logger: Logger, input: LLMCommands.MessageHistoryCompletionRequest, progress: ExecutionProgress): Future[String] = {
        prompts.update(_ :+ input.history.orderedMessages.last.text)
        Future.successful("""{"hints":[{"text":"Which line computes the result?","evidenceIds":["check-1"]}]}""")
      }
    }
    val llm = new Llm
    val call = ujson.Obj("target" -> "area", "arguments" -> ujson.Arr(
      ujson.Obj("kind" -> "int", "value" -> "2"), ujson.Obj("kind" -> "int", "value" -> "3")))
    val context = TestExecutionContext(ExecutionClient(List(new Worker(report("failed", "assertion", "testInvocation" -> call)), llm)),
      languageTexts = Some(resolver))
    val state = exercise.defaultValue
    grader.resultFor(state, context).flatMap { result =>
      assertEquals(result.verdict, Some(Verdict.Incorrect))
      assert(result.additionalData.flatMap(_.testInvocation).exists(_.entry match {
        case ProgramEntry.Call(function, _) => function.name == "area"
        case _ => false
      }))
      val answers = OfflineController.of(exercise)
      answers.updateHistory(exercise)(_.addGrading(result))
      exercise.scaffoldingElements.head.handleFeedbackGeneration(state, HintRequest.OfAnswer, answers.feedback(exercise).evidenceFor(state), context).map { _ =>
        val check = ujson.read(llm.prompts.now().head)("checks")(0)
        assertEquals(check("id").str, "check-1")
        assertEquals(check("status").str, "incorrect")
        assertEquals(check("required").bool, true)
        assertEquals(check("description").str, "Checks the area.")
        assertEquals(check("testCall")("method").str, "area")
        assertEquals(check("testCall")("arguments").arr.map(_("value").str).toList, List("2", "3"))
        assert(!check("testCall").obj.contains("firstDifference"))
      }
    }
  }
}
