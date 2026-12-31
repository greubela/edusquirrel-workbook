package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps

import it.evadid.homepage.webElements.basic.LatestResultStatus
import it.evadid.core.util.browser.Polling.pollUntil
import it.evadid.vm.execution.{FunctionReference, ProgramValue}

import it.evadid.core.datastructures.language.LanguageMapContentId

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.webElements.editor.code.eva.program.PreviewRuns
import it.evadid.vm.execution.{ProgramEntry, ProgramRunRequest}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.ExecutionContextInformation
import org.scalajs.dom

import scala.concurrent.ExecutionContext
import scala.concurrent.duration.*
import it.evadid.vm.conversion.dependencies.KnownDependencies

class StepPanelsDomSpec extends EditorDomSuite {
  private given ExecutionContext = ExecutionContext.global

  private val templates = Map(
    "turtlesteps-command" -> "Step _: _", "sortsteps-swap" -> "Swap _ and _",
    "sortsteps-get" -> "Read _: _", "sortsteps-stats" -> "_ swaps, _ sets, _ reads",
    "programdata-failed" -> "Failed:")

  private val runs = PreviewRuns.unrecorded(ExecutionContextInformation.default)

  private val status = LatestResultStatus.Labels(Val("updating"), Val("outdated: _"), Val("none yet: _"), Val(_.technical))

  private def sortRun(example: Seq[Int]) = ProgramRunRequest(ProgramEntry.Call(FunctionReference("sortiere"), Seq(ProgramValue.NumberList(example))))

  private def text(id: LanguageMapContentId): Signal[String] = Val(templates.getOrElse(id.entryKey, id.entryKey))

  private def find(root: dom.Element, selector: String): String = Option(root.querySelector(selector)).fold("")(_.textContent)

  private def click(root: dom.Element, key: String): Unit = root.querySelector(s"button[title='$key']").asInstanceOf[dom.HTMLButtonElement].click()

  test("the turtle panel replays the commands of the bound answer and follows changes") {
    val state: Var[ProgrammingState] = Var(ProgrammingState.fromRaw("forward(100)\nright(90)\nforward(50)\n", Python, KnownDependencies.libraries))
    val panel = new TurtleStepPanel(state.signal, text, status, 50.millis, it.evadid.homepage.control.analysis.LocalWorker.analyzer()).getDomElement()
    val close = mount(panel)
    val root = panel.ref
    (for {
      _ <- pollUntil(find(root, ".step-navigator__position") == "0 / 3", find(root, ".step-panel"))
      _ = assertEquals(find(root, ".step-panel__caption"), "turtlesteps-start", "the replay starts before the first step")
      _ = click(root, "stepnavigator-last")
      _ = assertEquals(find(root, ".step-panel__caption"), "Step 3: forward(50)")
      _ = click(root, "stepnavigator-previous")
      _ = assertEquals(find(root, ".step-panel__caption"), "Step 2: right(90)")
      _ = click(root, "stepnavigator-first")
      _ = assertEquals(find(root, ".step-panel__caption"), "turtlesteps-start")
      _ = state.set(ProgrammingState.fromRaw("forward(10)\n", Python, KnownDependencies.libraries))
      _ <- pollUntil(find(root, ".step-navigator__position") == "0 / 1", "debounced update")
      _ = state.set(ProgrammingState.fromRaw("public class Main { void broken( }", Java))
      // A program that cannot be read keeps the last drawing, outdated with the reason.
      _ <- pollUntil(find(root, ".latest-result__status").startsWith("outdated:"), find(root, ".step-panel"))
      _ = assertEquals(find(root, ".step-navigator__position"), "0 / 1")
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
    val panel = new SortStepPanel(state.signal, sortRun(Seq(3, 1, 2)), Seq(3, 1, 2), runs, text, status).getDomElement()
    val close = mount(panel)
    val root = panel.ref

    def values = (0 until root.querySelectorAll(".sort-bar__value").length).map(root.querySelectorAll(".sort-bar__value")(_).textContent)

    (for {
      _ <- pollUntil(find(root, ".step-navigator__position") == "0 / 2", find(root, ".step-panel"))
      _ = assertEquals(values, Seq("3", "1", "2"), "the replay starts with the example list")
      _ = click(root, "stepnavigator-last")
      _ = assertEquals(values, Seq("1", "2", "3"))
      _ = assert(root.querySelector(".step-panel__frame--correct") != null)
      _ = assertEquals(find(root, ".step-panel__caption"), "Swap 1 and 2")
      _ = assertEquals(root.querySelectorAll(".sort-bar--changed").length, 2)
      _ = assertEquals(find(root, ".step-panel__stats"), "2 swaps, 0 sets, 10 reads")
      _ = click(root, "stepnavigator-first")
      _ = assertEquals((values, find(root, ".step-panel__caption")), (Seq("3", "1", "2"), "sortsteps-start"))
      _ = assert(root.querySelector(".step-panel__frame--correct") == null)
      toggle = root.querySelector("input[type='checkbox']").asInstanceOf[dom.HTMLInputElement]
      _ = toggle.click()
      // Two changes that exchange two values replay as one swap, after the reads of the helper.
      _ <- pollUntil(find(root, ".step-navigator__position") == "0 / 13", "length, ten reads and two swaps")
      _ = click(root, "stepnavigator-next")
      _ = click(root, "stepnavigator-next")
      _ = assertEquals(find(root, ".step-panel__caption"), "Read 0: 3")
      _ = assertEquals(root.querySelectorAll(".sort-bar--read").length, 1)
    } yield ()).andThen(_ => close())
  }

  test("the sort panel explains a missing sort function") {
    val state: Var[ProgrammingState] = Var(ProgrammingState.fromRaw("def andere():\n    pass\n", Python))
    val panel = new SortStepPanel(state.signal, sortRun(Seq(2, 1)), Seq(2, 1), runs, text, status).getDomElement()
    val close = mount(panel)
    pollUntil(find(panel.ref, ".step-panel__problem").contains("does not define sortiere"), find(panel.ref, ".step-panel"))
      .map(_ => assertEquals(find(panel.ref, ".step-navigator__position"), "0 / 0"))
      .andThen(_ => close())
  }
}
