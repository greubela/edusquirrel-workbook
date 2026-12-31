package it.evadid.homepage.webElements.editor.code.eva.program

import it.evadid.homepage.webElements.basic.LatestResultStatus
import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.sync.Application
import it.evadid.workbook.session.user.UserId
import it.evadid.core.util.browser.Polling.pollUntil
import it.evadid.vm.execution.StaticRuns.*

import it.evadid.vm.diagnostics.Diagnostic
import it.evadid.vm.execution.{ExecutionOutcome, ProgramEngine, ProgramEntry}

import it.evadid.vm.execution.{ProgramEntry, ProgramRunRequest}

import it.evadid.homepage.control.analysis.ProgramAnalyzer

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.homepage.webElements.InteractionEditorTexts
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.core.datastructures.state.State
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.distribution.command.ExecutionProgress
import it.evadid.vm.worker.WorkerCommands
import it.evadid.vm.execution.RunnableProgram
import it.evadid.vm.worker.WorkerCommands.{RunPythonRequest, RunPythonResult}
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.webElements.editor.code.eva.EvaEditorLabels
import it.evadid.homepage.control.analysis.LocalWorker
import it.evadid.distribution.clients.SharedWorkerExecutionClient
import it.evadid.workbook.registry.Commands.given
import it.evadid.core.util.logging.BasicLogger
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.conversion.{Consequence, ConversionChange}
import it.evadid.vm.conversion.layer.{PipelineLayer, PipelineStepId, StructurePath}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.execution.python.PythonTurtleCalls
import it.evadid.vm.execution.{ProgramLogEvent, ProgramLogKind, ProgramRunRecord}
import it.evadid.workbook.abstractions.{ElementId, ExecutionContextInformation, ExecutionWorker, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.InteractionFormat.ProgrammingExerciseFormat
import it.evadid.workbook.abstractions.annotation.AnnotationRequest
import it.evadid.workbook.abstractions.feedback.{FeedbackFailure, FeedbackOutcome, FeedbackSource, FeedbackState}
import it.evadid.core.util.error.FailureCause
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramRunFormat
import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.programming.{ProgramRunAnnotator, ProgramTraceAnnotator}
import it.evadid.workbook.abstractions.annotation.WorkbookInteractionAnnotator
import it.evadid.vm.execution.ProgramLog
import it.evadid.vm.state.*
import it.evadid.workbook.model.{InteractionInfo, InteractionScope}
import it.evadid.workbook.sync.{SyncConnection, UpdateImportance, UsageContext}
import org.scalajs.dom

import java.time.Instant
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import it.evadid.vm.conversion.ProgrammingStateConverter
import scala.concurrent.duration.FiniteDuration

/** The program output tab over the whole chain: the exercise's feedback control runs the trace annotator, whose
  * worker of its own answers with the core analysis and a stand-in for Pyodide.
  */
class ProgrammingExecutionPanelSpec extends EditorDomSuite {
  private type F = ProgrammingExerciseFormat.type
  private val labels = ProgrammingExecutionLabels(Val("console"), Val("run"), Val("previous main"), Val("next main"), Val("runner"), Val("statically"), Val("in Pyodide"), Val("in Pyodide, else statically"), Val("choose runner"), Val("stop"), Val("debug"), Val("no debugging yet"), Val("running"), Val("stopped"), Val("finished"), Val("finished silently"), Val("unchanged:"), Val("unavailable"), Val("download"),
    Val("executed:"), Val("no main found"), Val("drafts left:"), Val("stops at:"), Val("not supported: _"), cause => Val(s"failed: $cause"),
    LatestResultStatus.Labels(Val("updating"), Val("outdated: _"), Val("none yet: _"), Val(_.technical)))
  private val usage = UsageContext(Application.Edusquirrel, Some(WorkbookId("workbook")), UserId("student"))

  private def entry(kind: ProgramLogKind, message: String) = ProgramLogEvent(Instant.EPOCH, kind, message)

  /** One programming exercise starting at `program`; `python` stands in for Pyodide and may report parts. */
  private final class Fixture(program: ProgrammingState,
      python: (RunPythonRequest, ExecutionProgress) => Future[RunPythonResult] = (request, _) => console(request),
      own: List[WorkbookInteractionAnnotator[ProgrammingState, ?]] = ProgramTraceAnnotator.all,
      workerTimeout: Option[FiniteDuration] = None) {
    val requests = State(Vector.empty[RunPythonRequest])
    /** The user's setting of how to run, here Pyodide; the automatic run after a change follows it. */
    val runner: Var[ProgramEngine] = Var(ProgramEngine.Pyodide)
    private val executor = ExecutionClient(Seq(
      WorkerCommands.programAnalysis.toLocalExecutionClient((request, _) => Future(ProgramAnalysis.of(request.state, request.entry))),
      WorkerCommands.runProgram.toReportingLocalExecutionClient((request, _, progress) =>
        WorkerCommands.runningProgram(request) { job =>
          requests.update(_ :+ job)
          // Like the worker's Python job: it starts, and its time limit counts, once it runs.
          progress.started()
          python(job, progress)
        })))
    val runWorkers = LocalWorker.Factory(executor)
    private val analysisWorkers = LocalWorker.Factory(executor)
    private val execution = new ExecutionContextInformation {
      def executor: ExecutionClient = ExecutionClient(Nil)

      def futureExecutionContext: ExecutionContext = queue

      override def preferredEngine: ProgramEngine = runner.now()

      override def isolatedExecution(timeout: FiniteDuration): Option[ExecutionWorker] = {
        // A worker stops at the run's time limit, or sooner where the test says so.
        val worker = runWorkers(workerTimeout.getOrElse(timeout).toMillis.toDouble)
        Some(ExecutionWorker(worker, () => worker.close()))
      }
    }
    val interaction: WorkbookInteractionElement[F] = new WorkbookInteractionElement[F] {
      override val elementId = ElementId("program")
      override val defaultValue = program
      override lazy val childrenOfThisElement = List.empty[WorkbookElement]
      override val associatedFactory = TextInteraction.factory
      override val annotationElements = own
    }
    val interactions: InteractionController = InteractionController(State(InteractionInfo.empty(usage)))
    interactions.bind(InteractionScope(usage, Seq(interaction), SyncConnection.offline.copy(execution = execution)))
    val answer: Signal[ProgrammingState] = interactions.answerSignal(interaction)
    lazy val trace: ProgramTraceSource = ProgramTraceSource.of(interactions, interaction, BasicLogger(), runner).getOrElse(fail("the exercise runs"))

    def setAnswer(value: ProgrammingState): Unit = interactions.setStateFromUserInteraction(interaction, value, UpdateImportance.MAJOR)

    def history = interactions.currentHistory(interaction)

    /** How the console run of `state` by `engine` that `request` asks for ended, as the session keeps it. */
    def recorded(state: ProgrammingState, engine: ProgramEngine = ProgramEngine.Pyodide,
        request: AnnotationRequest = AnnotationRequest.OfAnswer): Option[FeedbackOutcome[ProgramRunRecord]] =
      interactions.feedback(interaction).getCurrentStateOfAnnotation(ProgramRunFormat, state, ProgramTraceSource.engineOf(engine)(request)) match {
        case FeedbackState.Ended(outcome, _) => Some(outcome)
        case _ => None
      }

    /** The panel running the answer, as Eva derives its run state ([[ProgramRunState.of]]) from what committing the
      * drafts would write (here the answer), the drafts it leaves and what running changes (`running`).
      */
    def panel(running: Signal[Consequence] = Val(Consequence.Unchanged), left: Signal[Option[Seq[StructurePath]]] = Val(Some(Nil)),
        forced: Signal[ProgrammingState] = answer, reveal: Option[Observer[StructurePath]] = None): Element =
      ProgrammingExecutionPanel(ProgramRunState.shown(ProgramRunState.of(forced, left, running,
        ProgramAnalyzer(SharedWorkerExecutionClient(() => analysisWorkers()))), evaLabels),
        labels, trace, reveal = reveal).getDomElement()
  }

  private lazy val evaLabels = EvaEditorLabels.fromContent(id => Val(InteractionEditorTexts(id)), InteractionEditorTexts.messages).copy(execution = labels)

  /** The job's value of a program run that completed ([[it.evadid.vm.execution.python.PythonConsoleProgram.outcome]]). */
  private val completed = ujson.Obj("outcome" -> "Completed")

  /** Runs the converted Python on the shared interpreter, standing in for Pyodide's console. */
  private def console(request: RunPythonRequest): Future[RunPythonResult] = Future {
    val execution = ProgrammingState.fromRaw(request.written.mkString, Python, KnownDependencies.libraries).toBeExpression.startupRun
    RunPythonResult(completed, ProgramLogEvent.printed(Instant.EPOCH, execution.stdout, execution.stderr))
  }

  private def button(root: dom.Element, label: String) = {
    val buttons = root.querySelectorAll("button")
    (0 until buttons.length).map(buttons(_)).find(_.textContent == label).get.asInstanceOf[dom.HTMLButtonElement]
  }

  private def run(root: dom.Element) = button(root, "run")

  private def stop(root: dom.Element) = button(root, "stop")

  private def text(root: dom.Element, selector: String) = root.querySelector(selector).textContent

  private def log(root: dom.Element) = text(root, "[role=log]")

  /** The status without the executed main method. */
  private def state(root: dom.Element) = text(root, ".programming-execution__state")

  Seq[ProgrammingState](
    ProgrammingStateTextBased.fromRaw("class Main { static void main(String[] args) { System.out.println(\"hello\"); System.out.println(); Turtle.forward(10); } }", Java, KnownDependencies.libraries),
    ProgrammingState.fromRaw("print(\"hello\")\nprint()\nforward(10)\n", Python, KnownDependencies.libraries)
  ).foreach { program =>
    test(s"${program.associatedLanguage} runs as a trace annotation with exact console newlines; Run on the unchanged program says it shows that run again") {
      val fixture = Fixture(program)
      val panel = fixture.panel()
      val close = mount(panel)
      pollUntil(!run(panel.ref).disabled, "the worker analysed the program").flatMap { _ =>
        run(panel.ref).click()
        pollUntil(log(panel.ref) == "hello\n\n", panel.ref.textContent)
      }.flatMap { _ =>
        assertEquals(fixture.requests.now().map(_.turtleCalls), Vector(PythonTurtleCalls.Traced))
        program match {
          case python: ProgrammingStateTextBased if python.associatedLanguage == Python => assertEquals(fixture.requests.now().head.files.map(_.text), Vector(python.toString), "Python runs as written");
          case _ => ()
        }
        assert(fixture.history.sourcedEvents.isEmpty, "runs stay in the session")
        assertEquals(fixture.recorded(program).map(_.completed), Some(true))
        assertEquals(state(panel.ref), "finished")
        pollUntil(fixture.runWorkers.created.forall(_.terminated), "the run's worker is released")
      }.flatMap { _ =>
        run(panel.ref).click()
        pollUntil(state(panel.ref) == "unchanged: finished", panel.ref.textContent)
      }.map { _ =>
        assertEquals(log(panel.ref), "hello\n\n")
        assertEquals(fixture.requests.now().size, 1, "the unchanged program's kept run answers")
      }.andThen(_ => close())
    }
  }

  test("Run runs the kind of run the setting chooses, each recording its own trace; the console shows only the chosen kind's, without tabs") {
    val program = ProgrammingState.fromRaw("print(\"hello\")\nforward(10)\n", Python, KnownDependencies.libraries)
    val fixture = Fixture(program, own = ProgramTraceAnnotator.all)
    fixture.runner.set(ProgramEngine.Static)
    val panel = fixture.panel()
    val close = mount(panel)
    pollUntil(!run(panel.ref).disabled, "the worker analysed the program").flatMap { _ =>
      run(panel.ref).click()
      pollUntil(log(panel.ref) == "hello\nTurtle -> forward(10)\n", panel.ref.textContent)
    }.flatMap { _ =>
      assert(fixture.requests.now().isEmpty, "a static run does not run Pyodide")
      assertEquals(fixture.recorded(program, ProgramEngine.Static).map(_.completed), Some(true))
      assertEquals(fixture.recorded(program), None)
      fixture.runner.set(ProgramEngine.Pyodide)
      run(panel.ref).click()
      pollUntil(fixture.recorded(program).nonEmpty && log(panel.ref) == "hello\n", panel.ref.textContent)
    }.flatMap { _ =>
      assertEquals(fixture.requests.now().size, 1)
      assertEquals(panel.ref.querySelectorAll("[role=tab]").length, 0, "both kinds have a result, but the console offers no tabs")
      run(panel.ref).click()
      pollUntil(state(panel.ref) == "unchanged: finished" && log(panel.ref) == "hello\n", panel.ref.textContent)
    }.flatMap { _ =>
      assertEquals(fixture.requests.now().size, 1, "the unchanged program's Pyodide run is shown again, not run again")
      fixture.runner.set(ProgramEngine.Static)
      pollUntil(log(panel.ref) == "hello\nTurtle -> forward(10)\n", "the static run's trace is shown again: " + panel.ref.textContent)
    }.map { _ =>
      assertEquals(fixture.recorded(program, ProgramEngine.Static).map(_.completed), Some(true),
        "both kinds keep their traces of the answer")
    }.andThen(_ => close())
  }

  test("entries appear while the program runs; Stop records them as stopped and terminates its worker") {
    val never = Promise[RunPythonResult]()
    val fixture = Fixture(ProgrammingState.fromRaw("while True:\n    pass\n", Python), (_, progress) => {
      progress.send(Seq(entry(ProgramLogKind.Output, "tick\n"), entry(ProgramLogKind.Call, "Turtle -> forward(5)")))
      never.future
    })
    val panel = fixture.panel()
    val close = mount(panel)
    pollUntil(!run(panel.ref).disabled, "analysed").flatMap { _ =>
      run(panel.ref).click()
      pollUntil(log(panel.ref) == "tick\nTurtle -> forward(5)\n", panel.ref.textContent)
    }.flatMap { _ =>
      assertEquals(state(panel.ref), "running")
      assert(!stop(panel.ref).hasAttribute("hidden") && !stop(panel.ref).disabled, "the running program can be stopped")
      stop(panel.ref).click()
      pollUntil(state(panel.ref) == "stopped", panel.ref.textContent)
    }.map { _ =>
      assertEquals(log(panel.ref), "tick\nTurtle -> forward(5)\n", "Stop keeps what the run logged")
      assert(fixture.runWorkers.created.head.terminated, "the endless loop's worker is terminated")
      assert(!run(panel.ref).hasAttribute("hidden") && !run(panel.ref).disabled, "the program can run again")
      assertEquals(fixture.recorded(fixture.interactions.currentValue(fixture.interaction)).map(_.isInstanceOf[FeedbackOutcome.Stopped[?]]),
        Some(true))
    }.andThen(_ => close())
  }

  test("a program that runs past its time limit is stopped: its worker is terminated and the console says why") {
    import scala.concurrent.duration.DurationInt
    val fixture = Fixture(ProgrammingState.fromRaw("while True:\n    print('tick')\n", Python), (_, progress) => {
      progress.send(Seq(entry(ProgramLogKind.Output, "tick\n")))
      Promise[RunPythonResult]().future
    }, workerTimeout = Some(200.millis))
    val panel = fixture.panel()
    val close = mount(panel)
    pollUntil(!run(panel.ref).disabled, "analysed").flatMap { _ =>
      run(panel.ref).click()
      pollUntil(panel.ref.querySelector(".program-console__error") != null, panel.ref.textContent)
    }.map { _ =>
      assert(log(panel.ref).startsWith("tick\n"), log(panel.ref))
      assertEquals(panel.ref.querySelector(".program-console__error").textContent, ProgramTraceAnnotator.timedOut(200.millis).technical, "the worker stopped at its own limit")
      assert(fixture.runWorkers.created.forall(_.terminated), "the endless loop's worker is terminated")
      assert(!run(panel.ref).disabled, "the program can run again")
    }.andThen(_ => close())
  }

  test("a failed run shows what it logged, then the program's frames and error, without the runtime's") {
    val program = ProgrammingState.fromRaw("def divide():\n    print(1/0)\ndivide()\n", Python)
    // The runtime ends the run with Python's traceback, which names the runtime's frames too; the program's are its file's.
    val file = RunnableProgram.writtenFiles(program).headOption.getOrElse(fail("the program runs as written"))
    val traceback = "Traceback (most recent call last):\n" +
      "  File \"<eva-runtime>\", line 370, in main\n" +
      "    exec(code, namespace, namespace)\n" +
      s"  File \"$file\", line 3, in <module>\n" +
      s"  File \"$file\", line 2, in divide\n" +
      "ZeroDivisionError: division by zero\n"
    val fixture = Fixture(program, (_, progress) => {
      progress.send(Seq(entry(ProgramLogKind.Output, "partial")))
      Future.successful(RunPythonResult(ujson.Obj("outcome" -> "Failed", "error" -> traceback), Seq(entry(ProgramLogKind.Output, "partial"))))
    })
    val panel = fixture.panel()
    val close = mount(panel)
    pollUntil(!run(panel.ref).disabled, "analysed").flatMap { _ =>
      run(panel.ref).click()
      pollUntil(panel.ref.querySelector(".program-console__error") != null, panel.ref.textContent)
    }.map { _ =>
      assertEquals(log(panel.ref),
        s"partial\n  File \"$file\", line 3, in <module>\n  File \"$file\", line 2, in divide\nZeroDivisionError: division by zero")
      assertEquals(panel.ref.querySelector(".program-console__error").textContent,
        s"\n  File \"$file\", line 3, in <module>\n  File \"$file\", line 2, in divide\nZeroDivisionError: division by zero")
    }.andThen(_ => close())
  }

  test("the trace belongs to its answer: committed answers run automatically, earlier runs go on, and remounting keeps the trace") {
    val earlier = Promise[RunPythonResult]()
    val looping = ProgrammingState.fromRaw("print('old')\nwhile True:\n    pass\n", Python)
    val fixture = Fixture(ProgrammingState.fromRaw("pass\n", Python), (request, progress) =>
      if request.written.exists(_.contains("while")) then {
        progress.send(Seq(entry(ProgramLogKind.Output, "old\n")));
        earlier.future
      } else console(request))
    val panel = fixture.panel()
    val close = mount(panel)
    fixture.setAnswer(looping)
    pollUntil(log(panel.ref) == "old\n", "the committed answer runs without a click: " + panel.ref.textContent).flatMap { _ =>
      fixture.setAnswer(ProgrammingState.fromRaw("print(2)\n", Python))
      assert(!fixture.runWorkers.created.head.terminated, "the earlier answer's run goes on")
      pollUntil(log(panel.ref) == "2\n", "the next answer runs too: " + panel.ref.textContent)
    }.flatMap { _ =>
      earlier.success(RunPythonResult(completed, Seq(entry(ProgramLogKind.Output, "old\n"), entry(ProgramLogKind.Output, "end\n"))))
      pollUntil(fixture.recorded(looping).exists(_.completed),
        "the earlier run is recorded for its answer")
    }.flatMap { _ =>
      assertEquals(log(panel.ref), "2\n", "the console shows the current answer's trace")
      fixture.setAnswer(looping)
      pollUntil(log(panel.ref) == "old\nend\n", "the earlier answer returns with its trace, without running again")
    }.flatMap { _ =>
      assertEquals(fixture.requests.now().size, 2)
      close()
      val again = fixture.panel()
      val closeAgain = mount(again)
      pollUntil(log(again.ref) == "old\nend\n", "a new panel shows the recorded trace").flatMap { _ =>
        fixture.setAnswer(ProgrammingState.fromRaw("x = 1\n", Python))
        pollUntil(state(again.ref) == "finished silently", "a run without output says so: " + again.ref.textContent)
      }.map { _ =>
        assertEquals(again.ref.querySelector(".programming-execution__main").textContent, "no main found", "a run without main says so")
      }.andThen(_ => closeAgain())
    }
  }

  test("a main method's flag runs that main alone, after the commit, and its trace records which one ran, its class and method links") {
    val source = "class First { public static void main(String[] args) { System.out.println(\"first\"); } }\n" +
      "class Second { public static void main(String[] args) { System.out.println(\"second\"); } }"
    val program = ProgrammingStateTextBased.fromRaw(source, Java, KnownDependencies.libraries)
    val second = ProgrammingStateConverter.mainEntries(program).orThrow(1).path
    val fixture = Fixture(program)
    val revealed = Var(Vector.empty[StructurePath])
    val panel = fixture.panel(reveal = Some(revealed.updater[StructurePath](_ :+ _)))
    val close = mount(panel)
    fixture.trace.run(AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(Some(second)))))
    pollUntil(log(panel.ref).endsWith("second\n"), panel.ref.textContent).map { _ =>
      assert(!log(panel.ref).contains("first\n"), log(panel.ref))
      assertEquals(fixture.requests.now().size, 1)
      assertEquals(fixture.recorded(program, request = AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(Some(second)))))
        .flatMap(_.arrived).map(_.main), Some(Some(second)))
      val main = panel.ref.querySelector(".programming-execution__main")
      assertEquals(main.textContent, "executed: Second.main()")
      // Its class and method are links selecting them in the editor.
      main.querySelectorAll("button").toSeq.foreach(_.asInstanceOf[dom.HTMLElement].click())
      assertEquals(revealed.now(), Vector(StructurePath(second.definitions.take(1)), second))
    }.andThen(_ => close())
  }

  /** What running changes: one change saying `message`. */
  private def changes(message: String): Consequence = Consequence.Changes(Vector(ConversionChange(PipelineLayer.Normalized,
    PipelineStepId("spec"), Diagnostic.notice(MessageText.Untranslated(message)))))

  test("while running would commit relevant changes, Run warns of them and still runs") {
    val fixture = Fixture(ProgrammingState.fromRaw("print(1)\n", Python, KnownDependencies.libraries))
    val running = Var[Consequence](Consequence.Unchanged)
    val panel = fixture.panel(running.signal)
    val close = mount(panel)
    val runButton = run(panel.ref)

    def description = panel.ref.querySelector("#" + runButton.getAttribute("aria-describedby")).textContent

    def warned = runButton.querySelector(".programming-execution__warning") != null

    pollUntil(!runButton.disabled, "the worker analysed the program").map { _ =>
      assertEquals((warned, description), (false, ""))
      running.set(changes("x += 2 becomes x = x + 2"))
      assert(warned && description.endsWith("\n• x += 2 becomes x = x + 2"), description)
      assert(!runButton.disabled, "a warned run runs")
      running.set(Consequence.Unchanged)
      assertEquals((warned, description), (false, ""))
    }.andThen(_ => close())
  }

  test("a program nothing of which can run cannot run and says why: Python that cannot be read, at its line") {
    val fixture = Fixture(ProgrammingState.fromRaw("forward(1)\nx +\n", Python, KnownDependencies.libraries))
    val panel = fixture.panel()
    val close = mount(panel)
    val message = panel.ref.querySelector("[role=status]")
    pollUntil(message.textContent.nonEmpty, "the analysis explains the blocked run").map { _ =>
      assert(run(panel.ref).disabled)
      assert(message.textContent.startsWith("unavailable\n• line 2: "), message.textContent)
      assert(fixture.requests.now().isEmpty)
    }.andThen(_ => close())
  }

  test("a program runs as far as it goes: Run warns of the errors it stops at, before what running changes (D7)") {
    val fixture = Fixture(ProgrammingStateTextBased.fromRaw(
      "public class Main {\n  public static void main(String[] args) {\n    forward(10);\n    int y = = ;\n  }\n}", Java,
      KnownDependencies.libraries))
    val panel = fixture.panel(Val(changes("something")))
    val close = mount(panel)
    val runButton = run(panel.ref)

    def description = panel.ref.querySelector("#" + runButton.getAttribute("aria-describedby")).textContent

    pollUntil(!runButton.disabled, "the program runs up to what cannot be read").map { _ =>
      assert(runButton.querySelector(".programming-execution__warning") != null, "warned of where it stops")
      val stops = "stops at:\n• line 4: " + InteractionEditorTexts.english("message-unreadable").filledIn(Seq("int y = = ;")) + "\n\n"
      assert(description.startsWith(stops) && description.endsWith("\n• something"), description)
    }.andThen(_ => close())
  }

  test("drafts a forced commit leaves disable Run, which names where they are; meanwhile Run waits without a reason") {
    val fixture = Fixture(ProgrammingState.fromRaw("def main():\n    pass\nmain()\n", Python, KnownDependencies.libraries))
    val main = ProgrammingStateConverter.mainEntries(
      ProgrammingStateTextBased.fromRaw("def main():\n    pass\nmain()\n", Python)).orThrow.head.path
    val left = Var(Option(Seq(main)))
    val panel = fixture.panel(left = left.signal)
    val close = mount(panel)
    val runButton = run(panel.ref)

    def description = panel.ref.querySelector("#" + runButton.getAttribute("aria-describedby")).textContent

    def status = text(panel.ref, "[role=status]")

    Future.unit.flatMap { _ =>
      assert(runButton.disabled, "Run would not run the drafts left")
      assertEquals((description, status), ("drafts left:\n• main", "drafts left:\n• main"))
      left.set(None)
      assert(runButton.disabled, "Run waits while the forced commit is computed")
      assertEquals((description, status), ("", ""))
      left.set(Some(Nil))
      pollUntil(!runButton.disabled, "nothing is left: the answer runs once analysed")
    }.andThen(_ => close())
  }

  test("Run follows what the forced commit writes: a broken answer whose drafts fix it runs, a runnable one whose drafts break it does not") {
    // Python that cannot be read does not start at all.
    val broken = ProgrammingStateTextBased.fromRaw("y = 2\ny = = 3\n", Python, KnownDependencies.libraries)
    val fixed = ProgrammingStateTextBased.fromRaw("y = 2\ny += 1\n", Python, KnownDependencies.libraries)
    val fixture = Fixture(broken)
    val forced = Var[ProgrammingState](fixed)
    val panel = fixture.panel(Val(changes("y op= x")), forced = forced.signal)
    val close = mount(panel)
    val runButton = run(panel.ref)
    pollUntil(!runButton.disabled, "the fixed program runs, though the committed one cannot").flatMap { _ =>
      assert(runButton.querySelector(".programming-execution__warning") != null, "warned of what running changes")
      forced.set(broken)
      pollUntil(runButton.disabled && text(panel.ref, "[role=status]").startsWith("unavailable"),
        "the broken program cannot run: " + text(panel.ref, "[role=status]"))
    }.map { _ =>
      assert(text(panel.ref, "[role=status]").startsWith("unavailable\n• line 2: "), "the reason names what cannot be read, at its line")
      assert(runButton.querySelector(".programming-execution__warning") == null, "a blocked run warns of nothing")
    }.andThen(_ => close())
  }

  test("console lines: calls end the line before them, a failure follows the entries") {
    import ProgrammingExecutionPanel.Line
    // Reasons in their language-free form, as no language map is loaded.
    def lines(annotation: FeedbackState[ProgramRunRecord], stoppedAt: String = ProgrammingExecutionPanel.raisedAt) =
      ProgrammingExecutionPanel.lines(annotation, _.technical, stoppedAt)
    val trace = ProgramRunRecord.Console(ProgramRunRequest(), ExecutionOutcome.Completed, ProgramLog(Vector(entry(ProgramLogKind.Output, "a"),
      entry(ProgramLogKind.Call, "Turtle -> left(90)"), entry(ProgramLogKind.Call, "Turtle -> forward(1)"), entry(ProgramLogKind.Error, "warning\n"),
      entry(ProgramLogKind.Output, "b"))))
    assertEquals(lines(FeedbackState.Ended(FeedbackOutcome.Completed(trace.copy(outcome = ExecutionOutcome.Failed("boom"))), Instant.EPOCH)), Vector(
      Line(0, ProgramLogKind.Output, "a"), Line(1, ProgramLogKind.Call, "\nTurtle -> left(90)\n"),
      Line(2, ProgramLogKind.Call, "Turtle -> forward(1)\n"), Line(3, ProgramLogKind.Error, "warning\n"),
      Line(4, ProgramLogKind.Output, "b"), Line(5, ProgramLogKind.Error, "\nboom")))
    assertEquals(lines(FeedbackState.Running(Some(ProgramRunRecord.of(ProgramRunRequest(), Seq(entry(ProgramLogKind.Output, "x\n")))), Instant.EPOCH)),
      Vector(Line(0, ProgramLogKind.Output, "x\n")))
    assertEquals(lines(FeedbackState.Requested(Instant.EPOCH)), Vector.empty)
    assertEquals(lines(FeedbackState.NotRequested), Vector.empty)
    // A run that could not take place shows the parts that arrived, then why in English.
    assertEquals(lines(FeedbackState.Ended(FeedbackOutcome.Failed(FeedbackFailure(FailureCause.Unreachable, "Server unreachable"),
      Some(ProgramRunRecord.of(ProgramRunRequest(), Seq(entry(ProgramLogKind.Output, "x\n"))))), Instant.EPOCH)),
      Vector(Line(0, ProgramLogKind.Output, "x\n"), Line(1, ProgramLogKind.Error, "Server unreachable")))
  }

  test("a run stopped at code that cannot run says so in the page's words, without the written Python's frames (D7)") {
    import ProgrammingExecutionPanel.Line
    // Reasons in their language-free form, as no language map is loaded.
    def lines(annotation: FeedbackState[ProgramRunRecord], stoppedAt: String = ProgrammingExecutionPanel.raisedAt) =
      ProgrammingExecutionPanel.lines(annotation, _.technical, stoppedAt)
    def failed(log: Seq[ProgramLogEvent], message: String) =
      FeedbackState.Ended(FeedbackOutcome.Completed(ProgramRunRecord.of(ProgramRunRequest(), log, ExecutionOutcome.Failed(message))), Instant.EPOCH)

    val raised = "  File \"<workbook>\", line 9, in main\n  File \"<workbook>\", line 5, in _eva_not_supported\n" +
      "EvaNotSupported: int y = = ;"
    assertEquals(lines(failed(Seq(entry(ProgramLogKind.Output, "a\n")), raised),
      "Stopped at: _"), Vector(Line(0, ProgramLogKind.Output, "a\n"), Line(1, ProgramLogKind.Error, "Stopped at: int y = = ;")))
    // The static run's stop reads the same.
    assertEquals(lines(failed(Nil, "This part of the program cannot run: int y = = ;"), "Stopped at: _"), Vector(Line(0, ProgramLogKind.Error, "Stopped at: int y = = ;")))
    // Other errors stay as written.
    assertEquals(lines(failed(Nil, "NameError: x"), "Stopped at: _"), Vector(Line(0, ProgramLogKind.Error, "NameError: x")))
  }
}
