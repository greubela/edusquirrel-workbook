package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.core.datastructures.state.State
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.distribution.commandTypes.WorkerCommands
import it.evadid.distribution.commandTypes.WorkerCommands.{RunPythonRequest, RunPythonResult}
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.simulation.python.{ProgramLogEvent, ProgramLogKind, ProgramTrace, PythonTurtleCalls}
import it.evadid.workbook.abstractions.{ExecutionContextInformation, IsolatedExecution}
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
    private val client = ExecutionClient(Seq(
      WorkerCommands.programAnalysis.toLocalExecutionClient((request, _) => Future(ProgramAnalysis.of(request.state, request.environment))),
      WorkerCommands.runPython.toReportingLocalExecutionClient((request, _, progress) => {
        requests.update(_ :+ request)
        python(request, progress.send(_))
      })))
    val execution: ExecutionContextInformation = new TestExecutionContext() {
      override def isolatedExecution(): Option[IsolatedExecution] = Some(IsolatedExecution(client, () => closed.update(_ + 1)))
    }
  }

  test("a program runs as traced Python on a worker of its own; parts arrive while it runs and the worker closes") {
    val log = Seq(entry(ProgramLogKind.Output, "hello\n"), entry(ProgramLogKind.Call, "Turtle -> forward(10)"))
    val isolated = Isolated((_, report) => { report(log.take(1)); report(log.drop(1)); Future.successful(RunPythonResult(ujson.Null, log, Nil)) })
    val parts = State(Vector.empty[ProgramTrace])
    val java = ProgrammingState.fromRaw("class Main { static void main(String[] args) { System.out.println(\"hello\"); Turtle.forward(10); } }", Java)
    annotator.annotate(java, isolated.execution, part => parts.update(_ :+ part)).result.map { trace =>
      assertEquals(trace, ProgramTrace.of(log))
      assertEquals(parts.now(), Vector(ProgramTrace.of(log.take(1)), ProgramTrace.of(log.drop(1))))
      val request = isolated.requests.now().head
      assertEquals(request.turtleCalls, PythonTurtleCalls.Traced)
      assertEquals(request.code, ProgramAnalysis.of(java, ProgrammingEnvironment.all).python.toOption.get, "the Python form of the shared BeExpression")
      assertEquals(isolated.closed.now(), 1)
    }
  }

  test("a program without a Python form fails with the reason and never runs") {
    val isolated = Isolated((_, _) => Future.failed(AssertionError("must not run")))
    annotator.annotate(ProgrammingState.fromRaw("class {", Java), isolated.execution, _ => ()).result.failed.map { error =>
      assert(error.getMessage.nonEmpty)
      assert(isolated.requests.now().isEmpty)
      assertEquals(isolated.closed.now(), 1)
    }
  }

  test("cancelling closes the worker; without a worker of its own nothing runs") {
    val never = Promise[RunPythonResult]()
    val isolated = Isolated((_, _) => never.future)
    val run = annotator.annotate(ProgrammingState.fromRaw("while True:\n    pass\n", Python), isolated.execution, _ => ())
    run.cancel()
    assertEquals(isolated.closed.now(), 1)
    annotator.annotate(ProgrammingState.fromRaw("print(1)\n", Python), TestExecutionContext(), _ => ()).result.failed
      .map(error => assert(error.getMessage.contains("worker"), error.getMessage))
  }
}
