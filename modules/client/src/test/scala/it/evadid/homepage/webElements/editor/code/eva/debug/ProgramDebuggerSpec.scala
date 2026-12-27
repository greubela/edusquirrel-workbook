package it.evadid.homepage.webElements.editor.code.eva.debug

import it.evadid.vm.execution.{ExecutionOutcome, ProgramRunRequest}

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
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
import it.evadid.vm.state.ProgrammingState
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

  /** The recorded run of `program`: lines 1, 4, 2 (in `twice`), 5 and 6, which fails, then its final state. */
  private val steps = ProgramRunRecord.Stepped(ProgramRunRequest(recordSteps = true),
    ExecutionOutcome.Failed("NameError: name 'missing' is not defined"), Vector.empty, Vector(
      ProgramStep(1, Vector(StepFrame(None, 1, Vector.empty))),
      ProgramStep(4, Vector(StepFrame(None, 4, Vector.empty))),
      ProgramStep(2, Vector(StepFrame(None, 4, Vector.empty), StepFrame(Some("twice"), 2, Vector(StepVariable("x", "3", parameter = true))))),
      ProgramStep(5, Vector(StepFrame(None, 5, Vector(StepVariable("y", "6")))), Vector(ProgramLogEvent(at, ProgramLogKind.Output, "6\n"))),
      ProgramStep(6, Vector(StepFrame(None, 6, Vector(StepVariable("y", "6"))))),
      ProgramStep(6, Vector(StepFrame(None, 6, Vector(StepVariable("y", "6")))), ended = true)))

  /** The recorded steps as Eva receives them, and the requests for them. */
  private final class Recorded {
    val requests: Var[Vector[AnnotationRequest]] = Var(Vector.empty)
    val annotation: SteppedRuns = SteppedRuns(RequestedAnnotation(
      Val(FeedbackState.Ended(FeedbackOutcome.Completed(steps), at)),
      Val(Some(program)), request => requests.update(_ :+ request), () => (), Val(None)))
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
}
