package it.evadid.vm.execution.unittest

import it.evadid.workbook.registry.Commands.given
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.core.datastructures.state.State
import it.evadid.distribution.clients.{ExecutionClient, LocalExecutionClient}
import it.evadid.distribution.command.{ExecutionCommand, ExecutionProgress}
import it.evadid.vm.worker.WorkerCommands
import it.evadid.vm.worker.WorkerCommands.{RunPythonRequest, RunPythonResult}
import it.evadid.core.util.logging.Logger
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.vm.execution.{ExecutionOutcome, ProgramEntry, ProgramValue, RunnableProgram}
import it.evadid.vm.execution.ProgramLogEvent
import it.evadid.vm.execution.unittest.ProgrammingTestInvocation
import it.evadid.vm.state.ProgrammingState
import java.time.Instant
import munit.FunSuite

import scala.concurrent.{ExecutionContext, Future}

class ProgrammingTestRunnerSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val program = RunnableProgram.TestModule("def area(w, h):\n    return w * h\n")

  private final class Worker(reply: RunPythonRequest => Future[RunPythonResult]) extends LocalExecutionClient[RunPythonRequest, RunPythonResult] {
    val requests = State(Vector.empty[RunPythonRequest])

    override def canExecuteCommand(command: ExecutionCommand): Boolean = command.name == WorkerCommands.runPython.name

    override protected def rawExecution(logger: Logger, input: RunPythonRequest, progress: ExecutionProgress): Future[RunPythonResult] = {
      requests.update(_ :+ input)
      reply(input)
    }
  }

  private def worker(value: ujson.Value, stdout: String = "") =
    new Worker(_ => Future.successful(RunPythonResult(value, ProgramLogEvent.printed(Instant.EPOCH, stdout, ""))))

  private def report(status: String, reason: String, extra: (String, ujson.Value)*): ujson.Value =
    ujson.Obj.from(Seq("status" -> ujson.Str(status), "reason" -> ujson.Str(reason)) ++ extra)

  private def run(client: Worker, observeProgram: Boolean = false, observeInvocation: Boolean = false, tests: String = "assert area(2, 3) == 6") =
    ProgrammingTestRunner.execute(program, tests, client, observeProgram, observeInvocation, observeComparison = true)

  /** The verdict of `run`, or why it reached none. */
  private def verdict(run: Future[ProgrammingTestRunner.Result]): Future[Either[String, BeTestResult]] =
    run.map(result => Right(result.result)).recover { case error => Left(error.getMessage) }

  private val invalid = Left("The unit-test service returned an invalid result.")
  private def fault(outcome: ExecutionOutcome) = Right(BeTestResult.Failed(TestFailure.Program(outcome)))

  test("faults of the program are failed tests; only a run that reached no verdict fails") {
    val cases = Seq[((String, String), Either[String, BeTestResult])](
      ("passed", "") -> Right(BeTestResult.Passed),
      ("failed", "assertion") -> Right(BeTestResult.Failed(TestFailure.Assertion)),
      ("failed", "student-syntax") -> fault(ExecutionOutcome.Unrunnable("The program cannot be read.")),
      ("failed", "student-runtime") -> fault(ExecutionOutcome.Failed("The program raised an error.")),
      ("error", "execution-limit") -> fault(ExecutionOutcome.LimitExceeded),
      ("error", "java-execution") -> fault(ExecutionOutcome.Unrunnable("The program cannot be started as the test calls it.")),
      ("error", "invalid-tests") -> Left("The unit-test definition is invalid."),
      ("error", "test-runtime") -> Left("The unit tests could not be evaluated."),
      ("passed", "assertion") -> invalid)
    Future.traverse(cases) { case ((status, reason), expected) =>
      verdict(run(worker(report(status, reason)))).map(result => assertEquals(result, expected, s"$status/$reason"))
    }.map(_ => ())
  }

  test("the request carries source, tests and observation flags without capturing output") {
    val client = worker(report("passed", ""))
    run(client, observeProgram = true).map { _ =>
      val request = client.requests.now().head
      // One typed entry, its fields named as the harness's parameters.
      val harness = request.context("_eva_request")
      assertEquals(request.context.keySet, Set("_eva_request"))
      assertEquals(harness("source").str, program.source)
      assertEquals(harness("tests").str, "assert area(2, 3) == 6")
      assertEquals(harness("observe_program"), ujson.Bool(true))
      assertEquals(harness("publish_comparison"), ujson.Bool(false))
      assert(harness("turtle_primitives").obj.nonEmpty)
      assertEquals(harness("limits"), ujson.Obj("steps" -> 250000, "output" -> 4096, "commands" -> 10000))
      assert(!request.captureStdout && !request.captureStderr)
      assert(request.code.contains("def _eva_evaluate"))
    }
  }

  test("program observations are validated and decoded into turtle commands") {
    val observation = ujson.Obj("commandCount" -> 2, "commands" -> ujson.Arr(ujson.Arr("forward", 10), ujson.Arr("right", 90)))
    for {
      accepted <- run(worker(report("passed", "", "programObservation" -> observation)), observeProgram = true)
      unexpected <- verdict(run(worker(report("passed", "", "programObservation" -> observation))))
      badArity <- verdict(run(worker(report("passed", "", "programObservation" ->
        ujson.Obj("commandCount" -> 1, "commands" -> ujson.Arr(ujson.Arr("forward"))))), observeProgram = true))
      onError <- verdict(run(worker(report("failed", "student-runtime", "programObservation" -> observation)), observeProgram = true))
      nullObservation <- run(worker(report("passed", "", "programObservation" -> ujson.Null)), observeProgram = true)
    } yield {
      assertEquals(accepted.result, BeTestResult.Passed)
      assertEquals(accepted.programObservation.map(_.commandCount), Some(2))
      assertEquals(accepted.programObservation.map(_.commands.map(_.name.universalInterpretation())), Some(List("forward", "right")))
      assertEquals(accepted.programObservation.map(_.commands.head.args), Some(List(10.0)))
      assertEquals(unexpected, invalid)
      assertEquals(badArity, invalid)
      assertEquals(onError, invalid)
      assertEquals(nullObservation.programObservation, None)
    }
  }

  test("failed assertions may publish the invocation of a defined entry point") {
    val invocation = ujson.Obj("target" -> ujson.Null, "arguments" -> ujson.Arr())
    run(worker(report("failed", "assertion", "testInvocation" -> invocation)), observeInvocation = true).map { result =>
      assertEquals(result.result, BeTestResult.Failed(TestFailure.Assertion))
      assertEquals(result.testInvocation, Some(ProgrammingTestInvocation(ProgramEntry.start)))
    }
  }

  test("missing workers are unavailable, failing ones report why; polluted output and oversized inputs are rejected") {
    val tooLarge = Left("The unit-test input is empty or exceeds its limits.")
    for {
      none <- verdict(ProgrammingTestRunner.execute(program, "assert True", ExecutionClient(Nil)))
      failing <- verdict(run(new Worker(_ => Future.failed(IllegalStateException("offline")))))
      printed <- verdict(run(worker(report("passed", ""), stdout = "debug")))
      emptyTests <- verdict(run(worker(report("passed", "")), tests = "   "))
      longTests <- verdict(run(worker(report("passed", "")), tests = "x" * 8193))
    } yield {
      assertEquals(none, Left("Unit-test execution is unavailable."))
      assertEquals(failing, Left("Unit-test execution failed: offline"))
      assertEquals(printed, invalid)
      assertEquals(emptyTests, tooLarge)
      assertEquals(longTests, tooLarge)
    }
  }

  private def testModule(state: ProgrammingState) = RunnableProgram.of(state).testModule(shared = false)

  test("programs are prepared for unit-test execution from every supported representation") {
    assertEquals(RunnableProgram.of(ProgrammingState.fromRaw("x = 1", Python)).testModule(shared = false).map(_.source), Right("x = 1"))
    val java = testModule(ProgrammingState.fromRaw(
      "class Main { static void square(double size) { Turtle.forward(size); } static int is(int x) { return x; } " +
        "public static void main(String[] args) { square(is(3)); } }", Java))
    // Tests call a function by the name the written Python defines: a Python keyword with its trailing underscore.
    assert(java.exists(program => program.shared.exists(_.functions == Set("square", "is_")) &&
      program.source.contains("def is_(")), java)
    val snap = testModule(ProgrammingState.fromRaw("forward(10)", Python).toSnapStructured)
    assert(snap.isRight, snap)
    val expression = testModule(ProgrammingState.fromRaw("forward(10)", Python).toBeExpression)
    assert(expression.exists(_.source.contains("forward")), expression)
    assert(testModule(ProgrammingState.fromRaw("forward(10)", Python).toPythonState).isRight)
    assert(testModule(ProgrammingState.fromRaw("class {", Java)).isLeft)
  }

  test("invocation reports accept bounded scalar arguments and reject malformed values") {
    val valid = ujson.Obj("target" -> "area", "arguments" -> ujson.Arr(
      ujson.Obj("kind" -> "bool", "value" -> true), ujson.Obj("kind" -> "int", "value" -> "-12"),
      ujson.Obj("kind" -> "double", "value" -> java.lang.Long.toHexString(java.lang.Double.doubleToLongBits(1.5)))))
    val parsed = ProgrammingTestInvocation.fromReport(valid)
    assertEquals(parsed, Some(ProgrammingTestInvocation(ProgramEntry.call("area", ProgramValue.Bool(true), ProgramValue.Integer(-12),
      ProgramValue.Number(1.5)))))
    assertEquals(upickle.default.read[ProgrammingTestInvocation](upickle.default.write(parsed.get)), parsed.get)
    val invalid = Seq(
      ujson.Obj("target" -> "area"),
      ujson.Obj("target" -> " area", "arguments" -> ujson.Arr()),
      ujson.Obj("target" -> ujson.Null, "arguments" -> ujson.Arr(ujson.Obj("kind" -> "int", "value" -> "1"))),
      ujson.Obj("target" -> "f", "arguments" -> ujson.Arr(ujson.Obj("kind" -> "int", "value" -> "01"))),
      ujson.Obj("target" -> "f", "arguments" -> ujson.Arr(ujson.Obj("kind" -> "double", "value" -> "7ff0000000000000"))),
      ujson.Obj("target" -> "f", "arguments" -> ujson.Arr(ujson.Obj("kind" -> "text", "value" -> "x"))),
      ujson.Obj("target" -> "f", "arguments" -> ujson.Arr.from(Seq.fill(9)(ujson.Obj("kind" -> "bool", "value" -> false)))),
      ujson.Str("area"))
    invalid.foreach(value => assertEquals(ProgrammingTestInvocation.fromReport(value), None, value.render()))
    intercept[IllegalArgumentException](ProgrammingTestInvocation(ProgramEntry.Startup(Some(StructurePath(Vector.empty)))))
    intercept[IllegalArgumentException](ProgrammingTestInvocation(ProgramEntry.call("f", ProgramValue.NumberList(Seq(1)))))
  }

  test("command comparisons are read only with the requested flag and when consistent") {
    def comparisonWith(expected: Int) = ujson.Obj("actualCount" -> 2, "expectedCount" -> 2, "commandIndex" -> 1,
      "actual" -> ujson.Arr("forward", 10), "expected" -> ujson.Arr("forward", expected))

    val comparison = comparisonWith(20)
    val report = ujson.Obj("target" -> "draw", "arguments" -> ujson.Arr(), "commandComparison" -> comparison)
    assertEquals(ProgrammingTestInvocation.fromReport(report, false).flatMap(_.commandComparison), None)
    val read = ProgrammingTestInvocation.fromReport(report, true).flatMap(_.commandComparison)
    assertEquals(read.map(c => (c.commandIndex, c.actual.map(_.args), c.expected.map(_.args))), Some((1, Some(List(10.0)), Some(List(20.0)))))
    val same = comparisonWith(10)
    assertEquals(ProgrammingTestInvocation.fromReport(ujson.Obj("target" -> "draw", "arguments" -> ujson.Arr(), "commandComparison" -> same), true)
      .flatMap(_.commandComparison), None)
  }
}
