package it.evadid.homepage.webElements.editor.code.eva.debug

import it.evadid.vm.execution.{ExecutionOutcome, ProgramLine, ProgramRunRequest, RunnableProgram}

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.util.browser.Polling.pollUntil
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.session.user.{FractionalCodeEditorConfig, FractionalEditorMode}
import it.evadid.homepage.webElements.InteractionEditorTexts
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.webElements.editor.code.component.pythoneditor.PythonComponentLanguage
import it.evadid.homepage.webElements.editor.code.eva.{EvaEditorContext, EvaEditorLabels, EvaEditorTab, EvaTestContext, EvaToolbarControls}
import it.evadid.homepage.webElements.editor.code.eva.program.{ProgrammingExecutionLabels, RequestedAnnotation}
import it.evadid.homepage.control.analysis.LocalWorker
import it.evadid.vm.execution.python.{ProgramStep, StepFrame, StepVariable}
import it.evadid.vm.execution.{ProgramLogEvent, ProgramLogKind, ProgramRunRecord}
import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ModuleIdPathBased, SourceKind, TextBasedProgramModule}
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.abstractions.annotation.AnnotationRequest
import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackState}
import org.scalajs.dom

import java.time.Instant
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

class ProgramDebuggerSpec extends EditorDomSuite {
  private val text: LanguageMapContentId => Signal[String] = id => Val(InteractionEditorTexts(id))
  private val labels = EvaEditorLabels.fromContent(text, InteractionEditorTexts.messages)
  private val at = Instant.EPOCH

  private val program = ProgrammingState.fromRaw("def twice(x):\n    return 2 * x\n\ny = twice(3)\nprint(y)\nmissing()\n", Python)

  /** The file `program` runs as. */
  private val file = RunnableProgram.writtenFiles(program).headOption.getOrElse(fail("the program runs as written"))

  private def line(number: Int): ProgramLine = ProgramLine(file, number)

  /** The recorded run of `program`: lines 1, 4, 2 (in `twice`), 5 and 6, which fails, then its final state. */
  private val steps = ProgramRunRecord.Stepped(ProgramRunRequest(recordSteps = true),
    ExecutionOutcome.Failed("NameError: name 'missing' is not defined"), Vector.empty, Vector(
      ProgramStep(line(1), Vector(StepFrame(None, line(1), Vector.empty))),
      ProgramStep(line(4), Vector(StepFrame(None, line(4), Vector.empty))),
      ProgramStep(line(2), Vector(StepFrame(None, line(4), Vector.empty), StepFrame(Some("twice"), line(2), Vector(StepVariable("x", "3", parameter = true))))),
      ProgramStep(line(5), Vector(StepFrame(None, line(5), Vector(StepVariable("y", "6")))), Vector(ProgramLogEvent(at, ProgramLogKind.Output, "6\n"))),
      ProgramStep(line(6), Vector(StepFrame(None, line(6), Vector(StepVariable("y", "6"))))),
      ProgramStep(line(6), Vector(StepFrame(None, line(6), Vector(StepVariable("y", "6")))), ended = true)))

  private def module(path: String, text: String) =
    TextBasedProgramModule(ModuleIdPathBased(path), ModuleFormat(SourceKind.PythonModule, ModuleEncoding.Source), text)

  /** A program of two files: main.py calls `twice` of Box.py. */
  private val files = ProgrammingStateTextBased(Vector(module("main.py", "from Box import twice\n\nprint(twice(3))\n"),
    module("Box.py", "def twice(x):\n    return 2 * x\n")), Set.empty)

  /** Its recorded run: Box.py's line 1, main.py's lines 1 and 3, Box.py's line 2 (in `twice`), then its final state. */
  private val filesSteps = ProgramRunRecord.Stepped(ProgramRunRequest(recordSteps = true), ExecutionOutcome.Completed, Vector.empty, Vector(
    ProgramStep(ProgramLine("Box.py", 1), Vector(StepFrame(None, ProgramLine("Box.py", 1), Vector.empty))),
    ProgramStep(ProgramLine("main.py", 1), Vector(StepFrame(None, ProgramLine("main.py", 1), Vector.empty))),
    ProgramStep(ProgramLine("main.py", 3), Vector(StepFrame(None, ProgramLine("main.py", 3), Vector.empty))),
    ProgramStep(ProgramLine("Box.py", 2), Vector(StepFrame(None, ProgramLine("main.py", 3), Vector.empty),
      StepFrame(Some("twice"), ProgramLine("Box.py", 2), Vector(StepVariable("x", "3", parameter = true))))),
    ProgramStep(ProgramLine("main.py", 3), Vector(StepFrame(None, ProgramLine("main.py", 3), Vector.empty)), ended = true)))

  /** The recorded steps as Eva receives them, and the requests for them. */
  private final class Recorded(run: ProgramRunRecord.Stepped = steps, recorded: ProgrammingState = program) {
    val requests: Var[Vector[AnnotationRequest]] = Var(Vector.empty)
    val annotation: SteppedRuns = SteppedRuns(RequestedAnnotation(
      Val(FeedbackState.Ended(FeedbackOutcome.Completed(run), at)),
      Val(Some(recorded)), request => requests.update(_ :+ request), () => (), Val(None)))
  }

  private def label(key: String): String = InteractionEditorTexts(InteractionEditorLabel.ProgramDebugger(key))

  private def button(root: dom.Element, title: String): dom.HTMLButtonElement =
    root.querySelectorAll("button").toSeq.collectFirst { case found: dom.HTMLButtonElement if found.title == title => found }
      .getOrElse(fail(s"no button $title"))

  test("the debugger shows each recorded step: the line that runs next, the calls' variables and the output so far, then the final state") {
    val recorded = Recorded()
    val debugger = ProgramDebugger(recorded.annotation, LocalWorker.analyzer(), labels.debugger, labels.execution, Val(false), div())
    val element = debugger.getDomElement()
    val close = mount(element)
    val root = element.ref

    def status = root.querySelector("[role=status]").textContent

    // The rows of the variables' table that name a variable and its value.
    def variables = root.querySelectorAll("table tr").toSeq.filter(_.children.length == 2)
      .map(_.textContent.replace("▸", "").replace("▾", ""))

    def output = root.querySelector("[role=log]").textContent

    def next(): Unit = button(root, InteractionEditorTexts(InteractionEditorLabel.StepNavigator("Next"))).click()

    try {
      assertEquals(recorded.requests.now(), Vector(AnnotationRequest.Run(recorded.annotation.request)),
        "opening it requests the answer's stepped run")
      assertEquals(status, label("Next").filledIn(Seq("1")))
      next()
      next()
      assertEquals(status, label("Next").filledIn(Seq("2")))
      assertEquals(variables, Seq(s"x${label("Parameter")}3"), "the call of twice with its parameter; the module has none yet")
      assertEquals(output, "")
      next()
      next()
      assertEquals(variables, Seq("y6"))
      assertEquals(output, "6\n", "what line 5 printed")
      next()
      assertEquals(status, label("End"))
      assertEquals(variables, Seq("y6"), "the final state's variables")
      assert(root.querySelectorAll("button").toSeq.exists(found => found.asInstanceOf[dom.HTMLButtonElement].title ==
        InteractionEditorTexts(InteractionEditorLabel.StepNavigator("Next")) && found.asInstanceOf[dom.HTMLButtonElement].disabled),
        "the final state is the last step")
      assert(output.startsWith("6\n") && output.contains("NameError"), s"the reason the run failed at its end: $output")
    } finally close()
  }

  test("Python's Debug tab shows the debugger instead of the editor, and a mode tab shows the editor again in that mode") {
    val recorded = Recorded()
    val debugging = Var(false)
    val config = Var(FractionalCodeEditorConfig(mode = FractionalEditorMode.Class))
    val context = EvaTestContext(labels).copy(debugger = Some(EvaEditorContext.Debugger(debugging.signal, debugging.set, recorded.annotation)),
      analyzer = LocalWorker.analyzer())
    val views = PythonComponentLanguage.forEvaTab.content(EvaEditorTab.Binding(Var(program), config, context)) match {
      case found: DebuggableEditor => found
      case other => fail(s"Python's tab shows no debugger: $other")
    }
    val element = div(child <-- views.shown.map(_.asInstanceOf[EvaToolbarControls].toolbarControls), views.getDomElement())
    val close = mount(element)
    val root = element.ref

    def shown = views.shown.observe(using unsafeWindowOwner).now()

    try {
      assert(!shown.isInstanceOf[ProgramDebugger], "the editor first")
      button(root, label("Tab")).click()
      assert(shown.isInstanceOf[ProgramDebugger], "Debug shows the debugger")
      assertEquals(recorded.requests.now(), Vector(AnnotationRequest.Run(recorded.annotation.request)))
      button(root, InteractionEditorTexts(InteractionEditorLabel.CodeComponentEditor("ModeUml"))).click()
      assert(!shown.isInstanceOf[ProgramDebugger], "a mode tab shows the editor")
      assertEquals(config.now().mode, FractionalEditorMode.Uml)
    } finally close()
  }

  test("a program of several files shows a tab per file: the running file's is marked and chosen at each step, a tab or a call shows its file until the next step") {
    val recorded = Recorded(filesSteps, files)
    val debugger = ProgramDebugger(recorded.annotation, LocalWorker.analyzer(), labels.debugger, labels.execution, Val(false), div())
    val element = debugger.getDomElement()
    val close = mount(element)
    val root = element.ref

    def tabs = root.querySelectorAll("[role=tab]").toSeq.map(_.asInstanceOf[dom.HTMLButtonElement])

    def tab(name: String) = tabs.find(_.textContent.contains(name)).getOrElse(fail(s"no tab $name: ${tabs.map(_.textContent)}"))

    def selected = tabs.filter(_.getAttribute("aria-selected") == "true").map(_.textContent)

    def running = tabs.filter(_.querySelector(".program-debugger__running") != null).map(_.textContent)

    def next(): Unit = button(root, InteractionEditorTexts(InteractionEditorLabel.StepNavigator("Next"))).click()

    def calls = root.querySelectorAll("button.program-debugger__call-name").toSeq.map(_.asInstanceOf[dom.HTMLButtonElement])

    pollUntil(tabs.size == 2, "a tab per file once the program is analysed").map { _ =>
      try {
        assertEquals(selected, Seq("Box.py"), "the file whose line runs first")
        assertEquals(running, Seq("Box.py"))
        tab("main.py").click()
        assertEquals(selected, Seq("main.py"), "a tab shows its file")
        assertEquals(running, Seq("Box.py"), "the running file stays marked")
        next()
        assertEquals(selected, Seq("main.py"), "the next step shows the file of its line")
        next()
        next()
        assertEquals((selected, running), (Seq("Box.py"), Seq("Box.py")), "the call of twice runs in Box.py")
        assertEquals(root.querySelectorAll(".program-debugger__line").toSeq.map(_.textContent),
          Seq(label("FileLine").filledIn(Seq("main.py", "3")), label("FileLine").filledIn(Seq("Box.py", "2"))),
          "in a program of several files a call names its file")
        calls.headOption.getOrElse(fail("no call")).click()
        assertEquals(selected, Seq("main.py"), "picking a call shows its file")
        next()
        assertEquals((selected, running), (Seq("main.py"), Seq.empty), "the end shows the file the run ended in; nothing runs next")
      } finally close()
    }
  }
}
