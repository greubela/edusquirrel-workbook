package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps

import it.evadid.core.datastructures.language.LanguageMapContentId

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch.TurtleJsxGraphRenderer
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch.TurtleJsxGraphRenderer.{LineResult, RenderedLine, Scene}
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import org.scalajs.dom
import upickle.default.*

import scala.concurrent.ExecutionContext
import scala.concurrent.duration.*

class StepPanelsDomSpec extends EditorDomSuite {
  private given ExecutionContext = ExecutionContext.global
  private val templates = Map(
    "turtlesteps-command" -> "Step {step}: {command}", "sortsteps-swap" -> "Swap {first} and {second}",
    "sortsteps-get" -> "Read {index}: {value}", "sortsteps-stats" -> "{swaps} swaps, {sets} sets, {reads} reads",
    "programdata-failed" -> "Failed:", "programdata-unavailable" -> "Unavailable:")
  private def text(id: LanguageMapContentId): Signal[String] = Val(templates.getOrElse(id.entryKey, id.entryKey))
  private def find(root: dom.Element, selector: String): String = Option(root.querySelector(selector)).fold("")(_.textContent)
  private def click(root: dom.Element, key: String): Unit = root.querySelector(s"button[title='$key']").asInstanceOf[dom.HTMLButtonElement].click()

  test("line classes mark the current and upcoming strokes of a replay, keeping the jump style") {
    def line(result: LineResult, jump: Boolean = false) = RenderedLine(Point(0.0, 0.0), Point(1.0, 0.0), result, jump)
    assertEquals(TurtleJsxGraphRenderer.lineClasses(line(LineResult.Current)), "turtle-line turtle-line--current")
    assertEquals(TurtleJsxGraphRenderer.lineClasses(line(LineResult.Upcoming, jump = true)), "turtle-line turtle-line--upcoming turtle-line--jump")
    assertEquals(TurtleJsxGraphRenderer.lineClasses(line(LineResult.Correct)), "turtle-line turtle-line--correct")
    val scene = Scene(Seq(line(LineResult.Current)), Nil, Some(Point(1.0, 0.0)))
  }

  test("the turtle panel replays the commands of the bound answer and follows changes") {
    val state: Var[ProgrammingState] = Var(ProgrammingState.fromRaw("forward(100)\nright(90)\nforward(50)\n", Python))
    val panel = new TurtleStepPanel(state.signal, text, it.evadid.vm.conversion.dependencies.ProgrammingEnvironment.all, 50.millis, it.evadid.homepage.webElements.editor.code.EvaEditor.worker.LocalWorker.analyzer()).getDomElement()
    val close = mount(panel)
    val root = panel.ref
    (for {
      _ <- eventually(find(root, ".step-navigator__position") == "0 / 3", find(root, ".step-panel"))
      _ = assert(root.querySelector(".deferred-rendering__status--hidden") != null)
      _ = assertEquals(find(root, ".step-panel__caption"), "turtlesteps-start", "the replay starts before the first step")
      _ = click(root, "stepnavigator-last")
      _ = assertEquals(find(root, ".step-panel__caption"), "Step 3: forward(50)")
      _ = click(root, "stepnavigator-previous")
      _ = assertEquals(find(root, ".step-panel__caption"), "Step 2: right(90)")
      _ = click(root, "stepnavigator-first")
      _ = assertEquals(find(root, ".step-panel__caption"), "turtlesteps-start")
      _ = state.set(ProgrammingState.fromRaw("forward(10)\n", Python))
      _ = assertEquals(find(root, ".deferred-rendering__status"), "contentdisplay-renderingwaiting")
      _ <- eventually(find(root, ".step-navigator__position") == "0 / 1", "debounced update")
      // Unfinished code runs up to where it is unfinished, in Java as in Python.
      _ = state.set(ProgrammingState.fromRaw("public class Main { void broken( }", Java))
      _ <- eventually(find(root, ".step-panel__problem").startsWith("Failed:"), find(root, ".step-panel"))
    } yield ()).andThen(_ => close())
  }

  private val bubble = ProgrammingState.fromRaw(
    """def tausche(liste: list[int], i, j):
      |    merke = liste[i]
      |    liste[i] = liste[j]
      |    liste[j] = merke
      |
      |def sortiere(liste: list[int]):
      |    n = len(liste)
      |    for d in range(n):
      |        for i in range(n - 1 - d):
      |            if liste[i] > liste[i + 1]:
      |                tausche(liste, i, i + 1)
      |""".stripMargin, Python)

  test("the sort panel replays changes as bars, can include reads and marks the sorted result") {
    val state: Var[ProgrammingState] = Var(bubble)
    val panel = new SortStepPanel(state, "sortiere", Seq(3, 1, 2), text).getDomElement()
    val close = mount(panel)
    val root = panel.ref
    def values = (0 until root.querySelectorAll(".sort-bar__value").length).map(root.querySelectorAll(".sort-bar__value")(_).textContent)
    (for {
      _ <- eventually(find(root, ".step-navigator__position") == "0 / 2", find(root, ".step-panel"))
      _ = assertEquals(values, Seq("3", "1", "2"), "the replay starts with the example list")
      _ = click(root, "stepnavigator-last")
      _ = assertEquals(values, Seq("1", "2", "3"))
      _ = assert(root.querySelector(".sort-steps--sorted") != null)
      _ = assertEquals(find(root, ".step-panel__caption"), "Swap 1 and 2")
      _ = assertEquals(root.querySelectorAll(".sort-bar--changed").length, 2)
      _ = assertEquals(find(root, ".step-panel__stats"), "2 swaps, 0 sets, 10 reads")
      _ = click(root, "stepnavigator-first")
      _ = assertEquals((values, find(root, ".step-panel__caption")), (Seq("3", "1", "2"), "sortsteps-start"))
      _ = assert(root.querySelector(".sort-steps--sorted") == null)
      toggle = root.querySelector("input[type='checkbox']").asInstanceOf[dom.HTMLInputElement]
      _ = toggle.click()
      // Two changes that exchange two values replay as one swap, after the reads of the helper.
      _ <- eventually(find(root, ".step-navigator__position") == "0 / 13", "length, ten reads and two swaps")
      _ = click(root, "stepnavigator-next")
      _ = click(root, "stepnavigator-next")
      _ = assertEquals(find(root, ".step-panel__caption"), "Read 0: 3")
      _ = assertEquals(root.querySelectorAll(".sort-bar--read").length, 1)
    } yield ()).andThen(_ => close())
  }

  test("the sort panel explains a missing sort function") {
    val state: Var[ProgrammingState] = Var(ProgrammingState.fromRaw("def andere():\n    pass\n", Python))
    val panel = new SortStepPanel(state, "sortiere", Seq(2, 1), text).getDomElement()
    val close = mount(panel)
    eventually(find(panel.ref, ".step-panel__problem").contains("does not define sortiere"), find(panel.ref, ".step-panel"))
      .map(_ => assertEquals(find(panel.ref, ".step-navigator__position"), "0 / 0"))
      .andThen(_ => close())
  }
}
