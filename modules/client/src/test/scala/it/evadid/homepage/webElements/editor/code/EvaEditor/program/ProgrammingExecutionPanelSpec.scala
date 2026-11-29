package it.evadid.homepage.webElements.editor.code.EvaEditor.program

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.distribution.command.ExecutionProgress
import it.evadid.distribution.commandTypes.WorkerCommands
import it.evadid.distribution.commandTypes.WorkerCommands.{RunPythonRequest, RunPythonResult}
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.webElements.editor.code.EvaEditor.worker.{LocalWorker, SharedWorker}
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.simulation.python.{ProgramLogEvent, ProgramLogKind, PythonTurtleCalls}
import it.evadid.workbook.interactions.programming.state.*
import org.scalajs.dom

import scala.collection.mutable.ListBuffer
import scala.concurrent.{Future, Promise}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

class ProgrammingExecutionPanelSpec extends EditorDomSuite {
  private val labels = ProgrammingExecutionLabels(Val("console"), Val("run"), Val("stop"), Val("running"), Val("stopped"), Val("unavailable"), Val("download"))

  /** The worker's analysis is the core one; Pyodide is replaced by `python`, which records each request. */
  private final class Fixture(python: (RunPythonRequest, ExecutionProgress) => Future[RunPythonResult]) {
    def this(python: RunPythonRequest => Future[RunPythonResult]) = this((request, _) => python(request))
    val requests = ListBuffer.empty[RunPythonRequest]
    private val executor = ExecutionClient(Seq(
      WorkerCommands.programAnalysis.toLocalExecutionClient((request, _) => Future(ProgramAnalysis.of(request.state, request.environment))),
      WorkerCommands.runPython.toReportingLocalExecutionClient((request, _, progress) => { requests += request; python(request, progress) })))
    val analysisWorkers = LocalWorker.Factory(executor)
    val runWorkers = LocalWorker.Factory(executor)
    def panel(source: Signal[ProgrammingState]): Element =
      ProgrammingExecutionPanel(source, it.evadid.vm.conversion.dependencies.ProgrammingEnvironment.all, labels, ProgramAnalyzer(SharedWorker(() => analysisWorkers())), () => ProgramRunner(() => runWorkers())).getDomElement()
  }

  /** Runs the converted Python on the shared interpreter, standing in for Pyodide's console. */
  private def console(request: RunPythonRequest): Future[RunPythonResult] = Future {
    val execution = ProgrammingState.fromRaw(request.code, Python).toBeExpression.programExecution
    RunPythonResult(ujson.Null, it.evadid.vm.simulation.python.ProgramLogEvent.printed(java.time.Instant.EPOCH, execution.stdout, execution.stderr), Nil)
  }

  private def button(root: dom.Element, label: String) = {
    val buttons = root.querySelectorAll("button")
    (0 until buttons.length).map(buttons(_)).find(_.textContent == label).get.asInstanceOf[dom.HTMLButtonElement]
  }
  private def run(root: dom.Element) = button(root, "run")
  private def text(root: dom.Element, selector: String) = root.querySelector(selector).textContent

  Seq[ProgrammingState](
    ProgrammingStateJavaStructured.fromRaw("class Main { static void main(String[] args) { System.out.println(\"hello\"); System.out.println(); Turtle.forward(10); } }"),
    ProgrammingState.fromRaw("print(\"hello\")\nprint()\nforward(10)\n", Python)
  ).foreach { program =>
    test(s"${program.associatedLanguage} runs as Python in the worker with exact console newlines; turtle calls are traced, not printed") {
      val fixture = Fixture(console)
      val source = Var(program)
      val panel = fixture.panel(source.signal)
      val close = mount(panel)
      eventually(!run(panel.ref).disabled, "the worker analysed the program").flatMap { _ =>
        run(panel.ref).click()
        eventually(text(panel.ref, "[role=log]") == "hello\n\n", panel.ref.textContent)
      }.map { _ =>
        assertEquals(fixture.requests.map(_.turtleCalls).toList, List(PythonTurtleCalls.Traced))
        program match { case python: ProgrammingStatePythonStructured => assertEquals(fixture.requests.head.code, python.toString, "Python runs as written"); case _ => () }
      }.andThen(_ => close())
    }
  }

  test("a Java class with helpers, a loop and a static field runs from the side panel through its BeExpression") {
    val java = ProgrammingStateJavaStructured.fromRaw(
      """public class Main {
        |    static int count = 0;
        |    static int twice(int n) {
        |        return n * 2;
        |    }
        |    public static void main(String[] args) {
        |        for (int i = 1; i <= 3; i++) {
        |            count += twice(i);
        |            System.out.println(count);
        |        }
        |        Turtle.forward(count);
        |    }
        |}""".stripMargin)
    val fixture = Fixture(console)
    val panel = fixture.panel(Val(java))
    val close = mount(panel)
    eventually(!run(panel.ref).disabled, "the worker analysed the Java program").flatMap { _ =>
      run(panel.ref).click()
      eventually(text(panel.ref, "[role=log]") == "2\n6\n12\n", panel.ref.textContent)
    }.map { _ =>
      assertEquals(fixture.requests.map(_.code).toList, List(java.toPythonCode), "the Python printed from the Java answer's BeExpression")
    }.andThen(_ => close())
  }

  test("a program without a Python form cannot run and says why") {
    val fixture = Fixture(console)
    val panel = fixture.panel(Val(ProgrammingState.fromRaw("class {", Java)))
    val close = mount(panel)
    val message = panel.ref.querySelector("[role=status]")
    eventually(message.textContent.nonEmpty, "the analysis explains the blocked run").map { _ =>
      assert(run(panel.ref).disabled)
      assert(message.textContent.startsWith("unavailable ("), message.textContent)
      assert(fixture.requests.isEmpty)
    }.andThen(_ => close())
  }

  test("stopping and editing terminate the running worker and ignore its late result") {
    val pending = Promise[RunPythonResult]()
    val fixture = Fixture(_ => pending.future)
    val source = Var[ProgrammingState](ProgrammingState.fromRaw("while True:\n    pass\n", Python))
    val panel = fixture.panel(source.signal)
    val close = mount(panel)
    def stop = button(panel.ref, "stop")
    eventually(!run(panel.ref).disabled, "analysed").flatMap { _ =>
      run(panel.ref).click()
      eventually(!stop.disabled && text(panel.ref, "[role=status]") == "running", "running")
    }.flatMap { _ =>
      stop.click()
      assert(fixture.runWorkers.created.head.terminated, "the endless loop's worker is terminated")
      assertEquals(text(panel.ref, "[role=status]"), "stopped")
      pending.success(RunPythonResult(ujson.Null, it.evadid.vm.simulation.python.ProgramLogEvent.printed(java.time.Instant.EPOCH, "late", ""), Nil))
      source.set(ProgrammingState.fromRaw("print(1)\n", Python))
      eventually(!run(panel.ref).disabled, "the edited program is analysed")
    }.map { _ =>
      assertEquals(text(panel.ref, "[role=log]"), "", "a stopped run never reports output")
      assertEquals(text(panel.ref, "[role=status]"), "")
    }.andThen(_ => close())
  }

  test("the read-only console is shown before any run and adds the error stream after the output") {
    val fixture = Fixture(_ => Future.successful(RunPythonResult(ujson.Null, it.evadid.vm.simulation.python.ProgramLogEvent.printed(java.time.Instant.EPOCH, "out\n", "Traceback: boom"), Nil)))
    val panel = fixture.panel(Val(ProgrammingState.fromRaw("print(1)\n", Python)))
    val close = mount(panel)
    val log = panel.ref.querySelector("pre[role=log]")
    assert(log != null, "the console exists before the first run")
    assertEquals(log.textContent, "")
    assert(!log.hasAttribute("contenteditable"), "the console is not editable")
    eventually(!run(panel.ref).disabled, "analysed").flatMap { _ =>
      run(panel.ref).click()
      eventually(log.textContent == "out\nTraceback: boom", log.textContent)
    }.map { _ =>
      assertEquals(log.querySelector(".program-console__error").textContent, "Traceback: boom")
    }.andThen(_ => close())
  }

  test("the console shows output, errors and traced calls in their order, each call on a line of its own") {
    val at = java.time.Instant.EPOCH
    val log = Seq(ProgramLogEvent(at, ProgramLogKind.Output, "a"), ProgramLogEvent(at, ProgramLogKind.Call, "Turtle -> forward(100)"),
      ProgramLogEvent(at, ProgramLogKind.Call, "Turtle -> left(90)"), ProgramLogEvent(at, ProgramLogKind.Output, "b\n"),
      ProgramLogEvent(at, ProgramLogKind.Error, "warning\n"), ProgramLogEvent(at, ProgramLogKind.Output, "c\n"))
    val fixture = Fixture(_ => Future.successful(RunPythonResult(ujson.Null, log, Nil)))
    val panel = fixture.panel(Val(ProgrammingState.fromRaw("print(1)\n", Python)))
    val close = mount(panel)
    val console = panel.ref.querySelector("pre[role=log]")
    eventually(!run(panel.ref).disabled, "analysed").flatMap { _ =>
      run(panel.ref).click()
      eventually(console.textContent.nonEmpty, "the run finished")
    }.map { _ =>
      assertEquals(console.textContent, "a\nTurtle -> forward(100)\nTurtle -> left(90)\nb\nwarning\nc\n")
      val spans = console.querySelectorAll("span")
      assertEquals((0 until spans.length).map(i => spans(i).getAttribute("class") -> spans(i).textContent).toList, List(
        "program-console__output" -> "a", "program-console__call" -> "\nTurtle -> forward(100)\n", "program-console__call" -> "Turtle -> left(90)\n",
        "program-console__output" -> "b\n", "program-console__error" -> "warning\n", "program-console__output" -> "c\n"))
    }.andThen(_ => close())
  }

  test("a failed run shows its reason as an error") {
    val fixture = Fixture(_ => Future.failed(RuntimeException("ZeroDivisionError: division by zero")))
    val panel = fixture.panel(Val(ProgrammingState.fromRaw("print(1/0)\n", Python)))
    val close = mount(panel)
    eventually(!run(panel.ref).disabled, "analysed").flatMap { _ =>
      run(panel.ref).click()
      eventually(panel.ref.querySelector(".program-console__error") != null, panel.ref.textContent)
    }.map { _ =>
      assert(panel.ref.querySelector(".program-console__error").textContent.contains("ZeroDivisionError"))
    }.andThen(_ => close())
  }

  test("entries appear while the program runs, Stop keeps them, and a failure adds its reason after them") {
    val at = java.time.Instant.EPOCH
    val pending = Promise[RunPythonResult]()
    val reporter = Promise[ExecutionProgress]()
    val fixture = Fixture((_, progress) => { reporter.trySuccess(progress); pending.future })
    val panel = fixture.panel(Val(ProgrammingState.fromRaw("print(1)\n", Python)))
    val close = mount(panel)
    def log = text(panel.ref, "[role=log]")
    eventually(!run(panel.ref).disabled, "analysed").flatMap { _ =>
      run(panel.ref).click()
      reporter.future
    }.flatMap { progress =>
      progress.send(Seq(ProgramLogEvent(at, ProgramLogKind.Output, "1\n")))
      eventually(log == "1\n", log).flatMap { _ =>
        progress.send(Seq(ProgramLogEvent(at, ProgramLogKind.Call, "Turtle -> forward(1)")))
        eventually(log == "1\nTurtle -> forward(1)\n", log)
      }
    }.flatMap { _ =>
      assertEquals(text(panel.ref, "[role=status]"), "running")
      button(panel.ref, "stop").click()
      assertEquals(text(panel.ref, "[role=status]"), "stopped")
      assertEquals(log, "1\nTurtle -> forward(1)\n", "Stop keeps what the run logged")
      // A failed run without a result keeps its live entries.
      val failing = Fixture((_, progress) => {
        progress.send(Seq(ProgramLogEvent(at, ProgramLogKind.Output, "partial\n")))
        Future.failed(RuntimeException("boom"))
      })
      val other = failing.panel(Val(ProgrammingState.fromRaw("print(2)\n", Python)))
      val closeOther = mount(other)
      eventually(!run(other.ref).disabled, "analysed").flatMap { _ =>
        run(other.ref).click()
        eventually(other.ref.querySelector(".program-console__error") != null, other.ref.textContent)
      }.map { _ =>
        assert(text(other.ref, "[role=log]").startsWith("partial\n"), text(other.ref, "[role=log]"))
        assert(other.ref.querySelector(".program-console__error").textContent.contains("boom"))
      }.andThen(_ => closeOther())
    }.andThen(_ => close())
  }

  test("only the latest entries are shown, and each call ends the line printed before it") {
    val at = java.time.Instant.EPOCH
    val log = Vector.tabulate(ProgrammingExecutionPanel.maxShown + 3)(i => ProgramLogEvent(at, ProgramLogKind.Output, s"$i"))
      :+ ProgramLogEvent(at, ProgramLogKind.Call, "Turtle -> left(90)")
    val shown = ProgrammingExecutionPanel.lines(log)
    assertEquals(shown.size, ProgrammingExecutionPanel.maxShown)
    assertEquals(shown.head.index, 4)
    assertEquals(shown.last, ProgrammingExecutionPanel.Line(log.size - 1, ProgramLogKind.Call, "\nTurtle -> left(90)\n"))
  }

  test("the final log replaces entries shown while running") {
    val at = java.time.Instant.EPOCH
    val fixture = Fixture((_, progress) => {
      progress.send(Seq(ProgramLogEvent(at, ProgramLogKind.Output, "live\n")))
      Future(RunPythonResult(ujson.Null, Seq(ProgramLogEvent(at, ProgramLogKind.Call, "Turtle -> forward(5)"),
        ProgramLogEvent(at, ProgramLogKind.Output, "final\n")), Nil))
    })
    val panel = fixture.panel(Val(ProgrammingState.fromRaw("print(1)\n", Python)))
    val close = mount(panel)
    eventually(!run(panel.ref).disabled, "analysed").flatMap { _ =>
      run(panel.ref).click()
      eventually(text(panel.ref, "[role=log]") == "Turtle -> forward(5)\nfinal\n", text(panel.ref, "[role=log]"))
    }.map { _ =>
      assertEquals(panel.ref.querySelector("[role=log] span").getAttribute("class"), "program-console__call")
    }.andThen(_ => close())
  }
}
