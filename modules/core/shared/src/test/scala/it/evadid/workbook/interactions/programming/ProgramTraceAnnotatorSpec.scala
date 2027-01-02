package it.evadid.workbook.interactions.programming

import it.evadid.vm.state.ProgramFixtures

import it.evadid.vm.execution.robot.{Heading, RobotPosition, RobotWorld}
import it.evadid.vm.execution.{ExecutionOutcome, ModuleInputs, ProgramEngine, ProgramEntry, ProgramFile}

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.core.datastructures.state.State
import it.evadid.distribution.clients.{ExecutionClient, TimingOutExecutionClient}
import it.evadid.core.util.error.SerializedException
import it.evadid.vm.worker.WorkerCommands
import it.evadid.vm.worker.WorkerCommands.{RunPythonRequest, RunPythonResult}
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.layer.{Messages, StructureDefinition, StructurePath, StructureType}
import it.evadid.vm.execution.python.{PythonProgramErrorSpec, PythonRuntime, PythonTurtleCalls}
import it.evadid.vm.execution.{ProgramLogEvent, ProgramLogKind, ProgramRunRecord}
import it.evadid.workbook.abstractions.{ElementId, ExecutionContextInformation}
import it.evadid.workbook.interactions.programming.forms.{ExecutionWorker, ProgramFormCommands, ProgramForms, ProgramWorkers}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest}
import it.evadid.workbook.abstractions.feedback.FeedbackRun
import it.evadid.vm.execution.{ExecutionLimits, ProgramRunRequest, RunnableProgram}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.interactions.programming.programmingExerciseRobot.WorldTarget
import it.evadid.workbook.support.TestExecutionContext
import munit.FunSuite

import java.time.Instant
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.concurrent.duration.FiniteDuration

class ProgramTraceAnnotatorSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val annotator = ProgramRunAnnotator()

  /** `request` in Pyodide, as the console asks for it. */
  private def inPyodide(request: AnnotationRequest): AnnotationRequest = request match {
    case AnnotationRequest.OfAnswer => AnnotationRequest.Run(ProgramRunRequest(recordCalls = true, engine = ProgramEngine.Pyodide))
    case AnnotationRequest.Run(run) => AnnotationRequest.Run(run.copy(engine = ProgramEngine.Pyodide))
    case other => other
  }

  private def entry(kind: ProgramLogKind, message: String) = ProgramLogEvent(Instant.EPOCH, kind, message)

  /** A context whose programs run on `workers`. */
  private def running(workers: ProgramWorkers): ExecutionContextInformation =
    new TestExecutionContext() {
      override lazy val programs: ProgramForms = ProgramForms(ProgramFormCommands.execution, workers)
    }

  /** A worker of its own: programs prepared as the worker prepares them, their Python answered by `python`, reporting
    * parts first.
    */
  private final class Isolated(python: (RunPythonRequest, Seq[ProgramLogEvent] => Unit) => Future[RunPythonResult]) {
    val requests = State(Vector.empty[RunPythonRequest])
    val closed = State(0)
    val timeouts = State(Vector.empty[FiniteDuration])
    private val client = ExecutionClient(Seq(
      WorkerCommands.runProgram.toReportingLocalExecutionClient((request, _, progress) =>
        WorkerCommands.runningProgram(request) { job =>
          requests.update(_ :+ job)
          python(job, progress.send(_))
        })))
    val execution: ExecutionContextInformation = running(ProgramWorkers(isolated = timeout => {
      timeouts.update(_ :+ timeout)
      Some(ExecutionWorker(client, () => closed.update(_ + 1)))
    }))
    /** The page's shared worker answers through the executor; asking for a worker of its own is noted. */
    val shared: ExecutionContextInformation = running(ProgramWorkers(client, timeout => {
      timeouts.update(_ :+ timeout)
      None
    }))
  }

  test("a run bounded by its limits runs on the shared worker, needs no worker of its own and waits for no free one") {
    val isolated = Isolated((_, _) => Future.successful(RunPythonResult(ujson.Obj("outcome" -> "Completed"), Nil)))
    val graded = AnnotationRequest.Run(ProgramRunRequest.graded())
    assert(!annotator.limited(graded))
    assert(annotator.limited(inPyodide(AnnotationRequest.OfAnswer)))
    annotator.annotate(ProgrammingState.fromRaw("from turtle import *\n\nforward(10)\n", Python, Set(KnownDependencies.turtle)), graded, isolated.shared, _ => ()).result.map { run =>
      assertEquals(run.ranOn, ProgramEngine.Pyodide)
      assertEquals(isolated.requests.now().size, 1)
      assertEquals(isolated.timeouts.now(), Vector.empty)
    }
  }

  test("a program runs as traced Python on a worker of its own; parts arrive while it runs and the worker closes") {
    val log = Seq(entry(ProgramLogKind.Output, "hello\n"), entry(ProgramLogKind.Call, "Turtle -> forward(10)"))
    val isolated = Isolated((_, report) => {
      report(log.take(1));
      report(log.drop(1));
      Future.successful(RunPythonResult(ujson.Obj("outcome" -> "Completed"), log))
    })
    val parts = State(Vector.empty[ProgramRunRecord])
    val java = ProgrammingState.fromRaw("class Main { static void main(String[] args) { System.out.println(\"hello\"); Turtle.forward(10); } }", Java)
    val main = Some(mainOf("Main"))
    annotator.annotate(java, inPyodide(AnnotationRequest.OfAnswer), isolated.execution, part => parts.update(_ :+ part)).result.map { trace =>
      val request = ProgramRunRequest(ProgramEntry.Startup(main), recordCalls = true, engine = ProgramEngine.Pyodide)
      assertEquals(trace, ProgramRunRecord.of(request, log, ranOn = ProgramEngine.Pyodide), "the run records the main method it started at, tracing the program's calls")
      assertEquals(parts.now(), Vector(ProgramRunRecord.of(request, log.take(1), ExecutionOutcome.Cancelled, ProgramEngine.Pyodide),
        ProgramRunRecord.of(request, log.drop(1), ExecutionOutcome.Cancelled, ProgramEngine.Pyodide)), "parts of a running run have not ended")
      val job = isolated.requests.now().head
      assertEquals(job.turtleCalls, PythonTurtleCalls.Traced)
      assert(job.recordCalls, "Run traces the program's calls for the console")
      assertEquals(Right(job.files), ProgramAnalysis.of(java).python, "the Python form of the shared BeExpression")
      assertEquals(isolated.closed.now(), 1)
    }
  }

  private val twoMains = ProgrammingState.fromRaw("class First {\n    public static void main(String[] args) {\n        System.out.println(1);\n    }\n}\n\n" +
    "class Second {\n    public static void main(String[] args) {\n        System.out.println(2);\n    }\n}", Java)

  private def mainOf(owner: String) = StructurePath(Vector(StructureDefinition(StructureType.Class, owner),
    StructureDefinition(StructureType.Function, "main", Some(Vector("String[]")))))

  test("a run starts at the requested main method, else at the first one; a note names the one that ran") {
    val isolated = Isolated((_, _) => Future.successful(RunPythonResult(ujson.Obj("outcome" -> "Completed"), Nil)))

    def run(request: AnnotationRequest) = annotator.annotate(twoMains, inPyodide(request), isolated.execution, _ => ()).result

    assertEquals(AnnotationRequest.programRun(twoMains, AnnotationRequest.OfAnswer).map(_.entry), Some(ProgramEntry.Startup(Some(mainOf("First")))))
    assertEquals(AnnotationRequest.programRun(ProgrammingState.fromRaw("print(1)\n", Python), AnnotationRequest.OfAnswer).map(_.entry), Some(ProgramEntry.Startup(None)))
    run(AnnotationRequest.OfAnswer).zip(run(AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(Some(mainOf("Second"))))))).map { (first, second) =>
      assertEquals((first.main, second.main), (Some(mainOf("First")), Some(mainOf("Second"))))
      assertEquals(first.log.entries.map(_.message), Vector("Several main methods were found (in First, Second); only First.main was run.\n"))
      assertEquals(second.log.entries.map(_.message), Vector("Several main methods were found (in First, Second); only Second.main was run.\n"))
      assertEquals(second.log.entries.map(_.kind), Vector(ProgramLogKind.Warning))
      val ran = isolated.requests.now().map(job => Right(job.files): Either[String, Vector[ProgramFile]]).toSet
      assertEquals(ran, Set(ProgramAnalysis.of(twoMains).python, ProgramAnalysis.of(twoMains, ProgramRunRequest(ProgramEntry.Startup(Some(mainOf("Second"))))).python))
      assertEquals(RunnableProgram.of(ProgrammingState.fromRaw("class Main {\n    public static void main(String[] args) {\n    }\n}", Java),
        ProgramEntry.Startup(Some(mainOf("Main")))).startNotes(Instant.EPOCH), Vector.empty, "one main method needs no note")
    }
  }

  /** How a run that ends as the answer's result ends: the last part it completes its annotation with. */
  private def ended(run: FeedbackRun[ProgramRunRecord]): Future[ProgramRunRecord] = run.result.failed.map {
    case FeedbackRun.Ended(part: ProgramRunRecord) => part
    case other => fail(s"the run ended as the answer's result, not with $other")
  }

  test("a requested main method the program does not have ends as unrunnable without running") {
    val isolated = Isolated((_, _) => Future.failed(AssertionError("must not run")))
    ended(annotator.annotate(twoMains, inPyodide(AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(Some(mainOf("Third")))))), isolated.execution, _ => ())).map { trace =>
      assert(trace.outcome.isInstanceOf[ExecutionOutcome.Unrunnable], trace.outcome)
      assert(isolated.requests.now().isEmpty)
      assertEquals(isolated.closed.now(), 1)
    }
  }

  test("a program without a Python form (Python that cannot be read) ends as unrunnable with the reason and never runs") {
    val isolated = Isolated((_, _) => Future.failed(AssertionError("must not run")))
    ended(annotator.annotate(ProgrammingState.fromRaw("from turtle import *\n\nforward(1)\nx +\n", Python), inPyodide(AnnotationRequest.OfAnswer), isolated.execution, _ => ())).map { trace =>
      assert(trace.outcome.isInstanceOf[ExecutionOutcome.Unrunnable], trace.outcome)
      assert(isolated.requests.now().isEmpty)
      assertEquals(isolated.closed.now(), 1)
    }
  }

  test("a failed run records the program's error, not the runtime's frames; its frames only where the program runs as written") {
    val isolated = Isolated((_, report) => {
      report(Seq(entry(ProgramLogKind.Call, "main()")))
      Future.successful(RunPythonResult(ujson.Obj("outcome" -> "Failed", "error" -> PythonProgramErrorSpec.pyodideNameError.replace("<workbook>", "main.py")),
        Seq(entry(ProgramLogKind.Call, "main()"))))
    })

    def failure(state: ProgrammingState) = ended(annotator.annotate(state, inPyodide(AnnotationRequest.OfAnswer), isolated.execution, _ => ()))
      .map(trace => trace.failure.fold(fail(s"the run failed: $trace"))(_.technical))

    val python = ProgrammingState.fromRaw("def main():\n    my_test()\n\nmain()\n", Python)
    val java = ProgrammingState.fromRaw("class Main { static void main(String[] args) { System.out.println(1); } }", Java)
    failure(python).zip(failure(java)).map { (written, converted) =>
      assertEquals(written,
        "  File \"main.py\", line 11, in <module>\n  File \"main.py\", line 10, in main\nNameError: name 'my_test' is not defined")
      assertEquals(converted, "NameError: name 'my_test' is not defined", "Java runs as Python the student does not see")
      assertEquals((RunnableProgram.runsAsWritten(python), RunnableProgram.runsAsWritten(java)), (true, false))
    }
  }

  test("the reason of a failure the pool reports is the Python error it keeps as its cause, not the pool's message") {
    val reported = "ExecutionClientPool: all handlers for command worker.runProgram failed! 1 handlers tried; last handler failed because: " +
      "PythonError: Traceback (most recent call last):   File \"/lib/python314.zip/_pyodide/_base.py\", line 597, in eval_code_async     " +
      "await CodeRunner(     ...<9 lines>... .run_async(globals, locals)   File \"/lib/python314.zip/_pyodide/_base.py\", line 411, in run_async     " +
      "coroutine = eval(self.code, globals, locals)   File \"<exec>\", line 73, in <module>   File \"<exec>\", line 65, in __edusquirrel_run_program   " +
      "File \"<workbook>\", line 11, in <module>   File \"<workbook>\", line 10, in main NameError: name 'my_test' is not defined"
    val failure = SerializedException(reported, Some(SerializedException(PythonProgramErrorSpec.pyodideNameError)))
    assertEquals(ProgramTraceAnnotator.failed(failure, Set(PythonRuntime.programFile)),
      "  File \"<workbook>\", line 11, in <module>\n  File \"<workbook>\", line 10, in main\nNameError: name 'my_test' is not defined")
    assertEquals(ProgramTraceAnnotator.failed(SerializedException("Worker execution client closed"), Set(PythonRuntime.programFile)), "Worker execution client closed",
      "a failure that is no Python error keeps its message")
  }

  test("cancelling closes the worker; without a worker of its own nothing runs") {
    val never = Promise[RunPythonResult]()
    val isolated = Isolated((_, _) => never.future)
    val run = annotator.annotate(ProgrammingState.fromRaw("while True:\n    pass\n", Python), inPyodide(AnnotationRequest.OfAnswer), isolated.execution, _ => ())
    run.cancel()
    assertEquals(isolated.closed.now(), 1)
    annotator.annotate(ProgrammingState.fromRaw("print(1)\n", Python), inPyodide(AnnotationRequest.OfAnswer), TestExecutionContext(), _ => ()).result.failed
      .map(error => assert(error.getMessage.contains("worker"), error.getMessage))
  }

  test("the run's worker gets the request's time limit; a run past it ends as timed out with a reason saying so") {
    import scala.concurrent.duration.DurationInt
    val client = ExecutionClient(Seq(TimingOutExecutionClient(WorkerCommands.runProgram.name, 3.seconds)))
    val timeouts = State(Vector.empty[FiniteDuration])
    val closed = State(0)
    val execution = running(ProgramWorkers(isolated = timeout => {
      timeouts.update(_ :+ timeout)
      Some(ExecutionWorker(client, () => closed.update(_ + 1)))
    }))
    assertEquals(annotator.maxConcurrentRuns, 3)
    intercept[IllegalArgumentException](ProgramRunAnnotator(maxConcurrentRuns = 0))
    intercept[IllegalArgumentException](ExecutionLimits(maxSeconds = 0))
    ended(annotator.annotate(ProgrammingState.fromRaw("while True:\n    print('tick')\n", Python),
      inPyodide(AnnotationRequest.Run(ProgramRunRequest(limits = ExecutionLimits(maxSeconds = 3)))), execution, _ => ())).map { trace =>
      assertEquals(timeouts.now(), Vector(3.seconds))
      assertEquals(trace.outcome, ExecutionOutcome.TimedOut(ProgramTraceAnnotator.timedOut(3.seconds)))
      assertEquals(ProgramTraceAnnotator.timedOut(3.seconds), Messages("RunTimedOut", Messages.number(3)))
      assertEquals(closed.now(), 1)
    }
  }

  test("a static run executes the shared BeExpression here, without Pyodide: its output and turtle calls in order, from the requested main method") {
    val isolated = Isolated((_, _) => Future.failed(AssertionError("a static run does not run Python")))
    val program = ProgramFixtures.java(
      """class First {
        |    public static void main(String[] args) {
        |        System.out.println("square");
        |        for (int i = 0; i < 2; i++) {
        |            Turtle.forward(10.5);
        |            Turtle.left(90);
        |        }
        |        Turtle.color("red");
        |        System.err.println("done");
        |    }
        |}
        |
        |class Second {
        |    public static void main(String[] args) {
        |        System.out.println(1 / 0);
        |    }
        |}""".stripMargin)
    val static = ProgramTraceAnnotator.all().collectFirst { case run: ProgramRunAnnotator => run }.get

    def run(request: AnnotationRequest) = static.annotate(program, request, isolated.execution, _ => ()).result

    def logged(run: ProgramRunRecord) = (run.failure, run.main, run.log.entries.map(event => event.kind -> event.message))

    assertEquals(ProgramTraceAnnotator.all().map(_.format: AnnotationFormat[?, ?]), List(AnnotationFormat.ProgramRunFormat),
      "one annotator runs by every engine")
    assertEquals(AnnotationFormat.ProgramRunFormat.canonical(program, AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(Some(mainOf("First")))))),
      AnnotationFormat.ProgramRunFormat.canonical(program, AnnotationRequest.OfAnswer),
      "Run, the first main method's green flag and the startup run graders read are one run")
    run(AnnotationRequest.OfAnswer).flatMap { ran =>
      assertEquals(ran.request, ProgramRunRequest(ProgramEntry.Startup(Some(mainOf("First")))))
      assertEquals(logged(ran), (None, Some(mainOf("First")), Vector(
        ProgramLogKind.Warning -> "Several main methods were found (in First, Second); only First.main was run.\n",
        ProgramLogKind.Output -> "square\n",
        ProgramLogKind.Call -> "Turtle -> forward(10.5)", ProgramLogKind.Call -> "Turtle -> left(90)",
        ProgramLogKind.Call -> "Turtle -> forward(10.5)", ProgramLogKind.Call -> "Turtle -> left(90)",
        ProgramLogKind.Call -> "Turtle -> color('red')",
        ProgramLogKind.Error -> "done\n")))
      assertEquals((isolated.requests.now(), isolated.timeouts.now()), (Vector.empty, Vector.empty), "a static run needs no worker")
      run(AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(Some(mainOf("Second"))))))
    }.map { failed =>
      val (failure, main, _) = logged(failed)
      assert(failure.exists(_.technical.nonEmpty), "a failing run records the interpreter's reason")
      assertEquals(main, Some(mainOf("Second")))
    }
  }

  test("the learner's own run reads the exercise's inputs: lines, and the first world of a robot task") {
    val execution = TestExecutionContext()

    def ownRun(exercise: ProgrammingExercise, code: String) = {
      val runs = exercise.annotators.collectFirst { case runs: ProgramRunAnnotator => runs }.get
      runs.annotate(ProgrammingState.fromRaw(code, Python, exercise.initProgram.availableDependencies), runs.ownRequest(execution), execution, _ => ()).result
    }

    val reading = ProgrammingExercise(ElementId("reading"), ProgrammingState.fromRaw("", Python), ProgrammingEditorConfig.python,
      inputs = ModuleInputs(lines = Vector("Freitag")))
    val world = RobotWorld(2, 1, 1, RobotPosition(0, 0, Heading.East), Vector(Vector(0, 0)), Vector(Vector(false, false)), Vector(Vector(false, false)))
    val robot = ProgrammingExercise.recreateRobotWorld(ElementId("robot"), ProgrammingState.fromRaw("", Python), Seq(world -> WorldTarget.Fixed(world)))
    ownRun(reading, "print(input())\n").zip(ownRun(robot, "from robot import Robot\n\nRobot.move()\n")).map { (read, moved) =>
      assertEquals(read.outcome, ExecutionOutcome.Completed)
      assert(read.log.entries.exists(_.message == "Freitag\n"), read.log.entries)
      assertEquals(moved.outcome, ExecutionOutcome.Completed)
      assertEquals(moved.request.inputs, robot.inputs)
    }
  }

  test("the static startup run is the one the analysis holds; a run from another main runs here") {
    val analysed = State(Vector.empty[ProgrammingState])
    val execution = new TestExecutionContext() {
      override lazy val programs: ProgramForms = ProgramForms(WorkerCommands.programAnalysis.toLocalExecutionClient((request, _) => {
        analysed.update(_ :+ request.state)
        Future(ProgramAnalysis.of(request.state, request.run))
      }))
    }
    val static = ProgramRunAnnotator()
    static.annotate(twoMains, AnnotationRequest.OfAnswer, execution, _ => ()).result.flatMap { startup =>
      assertEquals(analysed.now(), Vector(twoMains))
      assertEquals(startup, ProgramAnalysis.of(twoMains).run)
      static.annotate(twoMains, AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(Some(mainOf("Second"))))), execution, _ => ()).result
    }.map { second =>
      assertEquals(analysed.now().size, 1, "only the startup run is the analysis's")
      assertEquals(second.main, Some(mainOf("Second")))
    }
  }

  test("an engine that cannot run a request ends it as unrunnable with the reason; Pyodide or static then runs statically, also without a worker") {
    val isolated = Isolated((_, _) => Future.failed(AssertionError("Pyodide observes nothing")))
    val program = ProgrammingState.fromRaw("print(1)\n", Python)
    val observing = ProgramRunRequest(engine = ProgramEngine.Pyodide, observe = true)
    ended(annotator.annotate(program, AnnotationRequest.Run(observing), isolated.execution, _ => ())).flatMap { refused =>
      assertEquals(refused.outcome, ExecutionOutcome.Unrunnable(ProgramTraceAnnotator.noObservations))
      assertEquals(refused.ranOn, ProgramEngine.Pyodide)
      assertEquals(isolated.timeouts.now(), Vector.empty, "no worker starts for a request Pyodide cannot run")
      val fallback = observing.copy(engine = ProgramEngine.PyodideOrStatic)
      annotator.annotate(program, AnnotationRequest.Run(fallback), isolated.execution, _ => ()).result
        .zip(annotator.annotate(program, AnnotationRequest.Run(ProgramRunRequest(engine = ProgramEngine.PyodideOrStatic)), TestExecutionContext(), _ => ()).result)
    }.map { (observed, withoutWorker) =>
      assertEquals((observed.ranOn, observed.outcome), (ProgramEngine.Static, ExecutionOutcome.Completed))
      assertEquals((withoutWorker.ranOn, withoutWorker.outcome), (ProgramEngine.Static, ExecutionOutcome.Completed))
      assertEquals(annotator.limited(AnnotationRequest.Run(ProgramRunRequest())), false, "a static run needs no worker, so it counts against no limit")
    }
  }
}
