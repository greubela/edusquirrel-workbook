package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.core.datastructures.state.State
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.distribution.commandTypes.WorkerCommands
import it.evadid.distribution.commandTypes.WorkerCommands.{RunPythonRequest, RunPythonResult}
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.conversion.layer.{StructureDefinition, StructurePath, StructureType}
import it.evadid.vm.simulation.python.{ProgramLogEvent, ProgramLogKind, ProgramTrace, PythonTurtleCalls}
import it.evadid.workbook.abstractions.{ExecutionContextInformation, IsolatedExecution}
import it.evadid.workbook.abstractions.annotation.AnnotationRequest
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.workbook.support.TestExecutionContext
import munit.FunSuite

import java.time.Instant
import scala.concurrent.{ExecutionContext, Future, Promise}

class ProgramTraceAnnotatorSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global
  private val annotator = ProgramTraceAnnotator(ProgrammingEnvironment.all)
  private def entry(kind: ProgramLogKind, message: String) = ProgramLogEvent(Instant.EPOCH, kind, message)

  /** A worker of its own: the core analysis, and Python that `python` answers, reporting parts first. */
  private final class Isolated(python: (RunPythonRequest, Seq[ProgramLogEvent] => Unit) => Future[RunPythonResult]) {
    val requests = State(Vector.empty[RunPythonRequest])
    val closed = State(0)
    val timeouts = State(Vector.empty[scala.concurrent.duration.FiniteDuration])
    private val client = ExecutionClient(Seq(
      WorkerCommands.programAnalysis.toLocalExecutionClient((request, _) => Future(ProgramAnalysis.of(request.state, request.environment, request.main))),
      WorkerCommands.runPython.toReportingLocalExecutionClient((request, _, progress) => {
        requests.update(_ :+ request)
        python(request, progress.send(_))
      })))
    val execution: ExecutionContextInformation = new TestExecutionContext() {
      override def isolatedExecution(timeout: scala.concurrent.duration.FiniteDuration): Option[IsolatedExecution] = {
        timeouts.update(_ :+ timeout)
        Some(IsolatedExecution(client, () => closed.update(_ + 1)))
      }
    }
  }

  test("a program runs as traced Python on a worker of its own; parts arrive while it runs and the worker closes") {
    val log = Seq(entry(ProgramLogKind.Output, "hello\n"), entry(ProgramLogKind.Call, "Turtle -> forward(10)"))
    val isolated = Isolated((_, report) => { report(log.take(1)); report(log.drop(1)); Future.successful(RunPythonResult(ujson.Null, log, Nil)) })
    val parts = State(Vector.empty[ProgramTrace])
    val java = ProgrammingState.fromRaw("class Main { static void main(String[] args) { System.out.println(\"hello\"); Turtle.forward(10); } }", Java)
    val main = Some(mainOf("Main"))
    annotator.annotate(java, AnnotationRequest.OfAnswer, isolated.execution, part => parts.update(_ :+ part)).result.map { trace =>
      assertEquals(trace, ProgramTrace.of(log, main), "the run records the main method it started at")
      assertEquals(parts.now(), Vector(ProgramTrace.of(log.take(1), main), ProgramTrace.of(log.drop(1), main)))
      val request = isolated.requests.now().head
      assertEquals(request.turtleCalls, PythonTurtleCalls.Traced)
      assertEquals(request.code, ProgramAnalysis.of(java, ProgrammingEnvironment.all).python.toOption.get, "the Python form of the shared BeExpression")
      assertEquals(isolated.closed.now(), 1)
    }
  }

  private val twoMains = ProgrammingState.fromRaw("class First {\n    public static void main(String[] args) {\n        System.out.println(1);\n    }\n}\n\n" +
    "class Second {\n    public static void main(String[] args) {\n        System.out.println(2);\n    }\n}", Java)
  private def mainOf(owner: String) = StructurePath(Vector(StructureDefinition(StructureType.Class, owner),
    StructureDefinition(StructureType.Function, "main", Some(Vector("String[]")))))

  test("a run starts at the requested main method, else at the first one; a note names the one that ran") {
    val isolated = Isolated((_, _) => Future.successful(RunPythonResult(ujson.Null, Nil, Nil)))
    def run(request: AnnotationRequest) = annotator.annotate(twoMains, request, isolated.execution, _ => ()).result
    assertEquals(ProgramTraceAnnotator.mainToRun(twoMains, AnnotationRequest.OfAnswer), Right(Some(mainOf("First"))))
    assertEquals(ProgramTraceAnnotator.mainToRun(ProgrammingState.fromRaw("print(1)\n", Python), AnnotationRequest.OfAnswer), Right(None))
    run(AnnotationRequest.OfAnswer).zip(run(AnnotationRequest.RunMain(mainOf("Second")))).map { (first, second) =>
      assertEquals((first.main, second.main), (Some(mainOf("First")), Some(mainOf("Second"))))
      assertEquals(first.entries.map(_.message), Vector("Several main methods were found (in First, Second); only First.main was run.\n"))
      assertEquals(second.entries.map(_.message), Vector("Several main methods were found (in First, Second); only Second.main was run.\n"))
      assertEquals(second.entries.map(_.kind), Vector(ProgramLogKind.Warning))
      val codes = isolated.requests.now().map(_.code).toSet
      assertEquals(codes, Set(ProgramAnalysis.of(twoMains).python.toOption.get, ProgramAnalysis.of(twoMains, main = Some(mainOf("Second"))).python.toOption.get))
      assertEquals(ProgramTraceAnnotator.startNotes(ProgrammingState.fromRaw("class Main {\n    public static void main(String[] args) {\n    }\n}", Java),
        Some(mainOf("Main"))), Nil, "one main method needs no note")
    }
  }

  test("a requested main method the program does not have fails without running") {
    val isolated = Isolated((_, _) => Future.failed(AssertionError("must not run")))
    annotator.annotate(twoMains, AnnotationRequest.RunMain(mainOf("Third")), isolated.execution, _ => ()).result.failed.map { error =>
      assertEquals(error.getMessage, "The program has no main method Third.main(String[]).")
      assert(isolated.requests.now().isEmpty)
      assertEquals(isolated.closed.now(), 1)
    }
  }

  test("a program without a Python form fails with the reason and never runs") {
    val isolated = Isolated((_, _) => Future.failed(AssertionError("must not run")))
    annotator.annotate(ProgrammingState.fromRaw("class {", Java), AnnotationRequest.OfAnswer, isolated.execution, _ => ()).result.failed.map { error =>
      assert(error.getMessage.nonEmpty)
      assert(isolated.requests.now().isEmpty)
      assertEquals(isolated.closed.now(), 1)
    }
  }

  test("cancelling closes the worker; without a worker of its own nothing runs") {
    val never = Promise[RunPythonResult]()
    val isolated = Isolated((_, _) => never.future)
    val run = annotator.annotate(ProgrammingState.fromRaw("while True:\n    pass\n", Python), AnnotationRequest.OfAnswer, isolated.execution, _ => ())
    run.cancel()
    assertEquals(isolated.closed.now(), 1)
    annotator.annotate(ProgrammingState.fromRaw("print(1)\n", Python), AnnotationRequest.OfAnswer, TestExecutionContext(), _ => ()).result.failed
      .map(error => assert(error.getMessage.contains("worker"), error.getMessage))
  }

  test("the run's worker gets the annotator's time limit; a run past it fails with a reason saying so") {
    import scala.concurrent.duration.DurationInt
    val analysis = WorkerCommands.programAnalysis.toLocalExecutionClient((request, _) => Future(ProgramAnalysis.of(request.state, request.environment, request.main)))
    val stalled = it.evadid.distribution.clients.TimingOutExecutionClient(WorkerCommands.runPython.name, 3.seconds)
    val client = it.evadid.distribution.clients.RoutedExecutionClient(command => if command.name == WorkerCommands.runPython.name then stalled else analysis)
    val timeouts = State(Vector.empty[scala.concurrent.duration.FiniteDuration])
    val closed = State(0)
    val execution = new TestExecutionContext() {
      override def isolatedExecution(timeout: scala.concurrent.duration.FiniteDuration): Option[IsolatedExecution] = {
        timeouts.update(_ :+ timeout)
        Some(IsolatedExecution(client, () => closed.update(_ + 1)))
      }
    }
    assertEquals(annotator.timeout, ProgramTraceAnnotator.defaultTimeout)
    assertEquals(annotator.maxConcurrentRuns, 3)
    intercept[IllegalArgumentException](ProgramTraceAnnotator(ProgrammingEnvironment.all, maxConcurrentRuns = 0))
    intercept[IllegalArgumentException](ProgramTraceAnnotator(ProgrammingEnvironment.all, 0.seconds))
    ProgramTraceAnnotator(ProgrammingEnvironment.all, 3.seconds).annotate(ProgrammingState.fromRaw("while True:\n    print('tick')\n", Python),
      AnnotationRequest.OfAnswer, execution, _ => ()).result.failed.map { error =>
      assertEquals(timeouts.now(), Vector(3.seconds))
      assertEquals(error.getMessage, ProgramTraceAnnotator.timedOut(3.seconds))
      assert(error.getMessage.contains("3 seconds"), error.getMessage)
      assertEquals(closed.now(), 1)
    }
  }
}
