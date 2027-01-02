package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.browser.Polling.pollUntil
import it.evadid.homepage.control.analysis.LocalWorker
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp.fullInfo
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.DerivedContentView
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.execution.ProgramValue
import it.evadid.vm.execution.robot.{Heading, RobotPosition, RobotWorld}
import it.evadid.vm.state.{ProgramFixtures, ProgrammingState}
import it.evadid.workbook.abstractions.{ElementId, InteractionEditorLabel}
import it.evadid.workbook.elements.{ContentView, ProgramSource, StepSource, WorldSource}
import it.evadid.workbook.interactions.programming.{ExerciseDataView, ProgrammingExercise}
import it.evadid.workbook.interactions.programming.programmingExerciseRobot.RecreateWorldGrader
import org.scalajs.dom

import scala.concurrent.ExecutionContext

class StepsViewSpec extends EditorDomSuite {
  private given ExecutionContext = ExecutionContext.global

  /** The steps `source` of `state` as an exercise's own answer. */
  private def panel(state: Signal[ProgrammingState], source: StepSource): Element = DerivedContentView(
    DerivedContentView.Sources(fullInfo, Some(ProgrammingExercise.free(ElementId("steps")) -> state), LocalWorker.programForms()),
    ContentView.Steps(source), Val("steps"))

  /** The steps in which `program`, outside an exercise and thus run without the page's worker, sorts `example`. */
  private def sorting(program: ProgrammingState, example: Int*): Element = panel(Val(program), StepSource.NumberList(ProgramSource.Fixed(program),
    ExerciseDataView.NumberList("sortiere", Seq(ProgramValue.NumberList(example)))))

  /** The label `key` in words, its places filled with `args`. */
  private def words(key: LanguageMapContentId, args: String*): String = fullInfo.signals.textSignal(key, args).observe(using unsafeWindowOwner).now()

  private def find(root: dom.Element, selector: String): String = Option(root.querySelector(selector)).fold("")(_.textContent)

  private def click(root: dom.Element, key: String): Unit = root.querySelector(s"button[title='${words(InteractionEditorLabel.StepNavigator(key))}']").asInstanceOf[dom.HTMLButtonElement].click()

  test("the steps of a drawing replay the commands of the bound answer and follows changes") {
    val state: Var[ProgrammingState] = Var(ProgramFixtures.python("from turtle import *\n\nforward(100)\nright(90)\nforward(50)\n"))
    val panel = this.panel(state.signal, StepSource.Drawing(ProgramSource.OwnAnswer))
    val close = mount(panel)
    val root = panel.ref
    (for {
      _ <- pollUntil(find(root, ".step-navigator__position") == "0 / 3", find(root, ".step-panel"))
      _ = assertEquals(find(root, ".step-panel__caption"), words(InteractionEditorLabel.TurtleSteps("Start")), "the replay starts before the first step")
      _ = click(root, "Last")
      _ = assertEquals(find(root, ".step-panel__caption"), words(InteractionEditorLabel.TurtleSteps("Command"), "3", "forward(50)"))
      _ = click(root, "Previous")
      _ = assertEquals(find(root, ".step-panel__caption"), words(InteractionEditorLabel.TurtleSteps("Command"), "2", "right(90)"))
      _ = click(root, "First")
      _ = assertEquals(find(root, ".step-panel__caption"), words(InteractionEditorLabel.TurtleSteps("Start")))
      _ = state.set(ProgramFixtures.python("from turtle import *\n\nforward(10)\n"))
      _ <- pollUntil(find(root, ".step-navigator__position") == "0 / 1", "debounced update")
      _ = state.set(ProgrammingState.fromRaw("public class Main { void broken( }", Java))
      // A program that cannot be read keeps the last drawing, outdated with the reason.
      _ <- pollUntil(root.querySelector(".latest-result--outdated") != null, find(root, ".step-panel"))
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

  test("the steps of a list replay changes as bars, can include reads") {
    val panel = sorting(bubble, 3, 1, 2)
    val close = mount(panel)
    val root = panel.ref

    def values = (0 until root.querySelectorAll(".sort-bar__value").length).map(root.querySelectorAll(".sort-bar__value")(_).textContent)

    (for {
      _ <- pollUntil(find(root, ".step-navigator__position") == "0 / 2", find(root, ".step-panel"))
      _ = assertEquals(values, Seq("3", "1", "2"), "the replay starts with the example list")
      _ = click(root, "Last")
      _ = assertEquals(values, Seq("1", "2", "3"))
      _ = assertEquals(find(root, ".step-panel__caption"), words(InteractionEditorLabel.SortSteps("Swap"), "1", "2"))
      _ = assertEquals(root.querySelectorAll(".sort-bar--changed").length, 2)
      _ = assertEquals(find(root, ".step-panel__stats"), words(InteractionEditorLabel.SortSteps("Stats"), "2", "0", "10"))
      _ = click(root, "First")
      _ = assertEquals((values, find(root, ".step-panel__caption")), (Seq("3", "1", "2"), words(InteractionEditorLabel.SortSteps("Start"))))
      toggle = root.querySelector("input[type='checkbox']").asInstanceOf[dom.HTMLInputElement]
      _ = toggle.click()
      // Two changes that exchange two values replay as one swap, after the reads of the helper.
      _ <- pollUntil(find(root, ".step-navigator__position") == "0 / 13", "length, ten reads and two swaps")
      _ = click(root, "Next")
      _ = click(root, "Next")
      _ = assertEquals(find(root, ".step-panel__caption"), words(InteractionEditorLabel.SortSteps("Get"), "0", "3"))
      _ = assertEquals(root.querySelectorAll(".sort-bar--read").length, 1)
    } yield ()).andThen(_ => close())
  }

  test("the steps of a list explain a missing sort function") {
    val panel = sorting(ProgrammingState.fromRaw("def andere():\n    pass\n", Python), 2, 1)
    val close = mount(panel)
    pollUntil(find(panel.ref, ".step-panel__problem").contains("does not define sortiere"), find(panel.ref, ".step-panel"))
      .map(_ => assertEquals(find(panel.ref, ".step-navigator__position"), "0 / 0"))
      .andThen(_ => close())
  }

  test("the steps of a robot exercise's own run open at the last one and say why the robot stopped") {
    val program = ProgrammingState.fromRaw("from robot import Robot\n\nRobot.turn_left()\nRobot.move()\nRobot.move()\n", Python, Set(KnownDependencies.robot))
    // Facing east on 2 × 1 fields, the second move runs into the wall.
    val world = RobotWorld(2, 1, 6, RobotPosition(0, 0, Heading.South), Vector(Vector(0, 0)), Vector(Vector(false, false)), Vector(Vector(false, false)))
    val exercise = ProgrammingExercise.free(ElementId("robot-steps")).copy(inputs = RecreateWorldGrader.inputs(world))
    inOpenWorkbookAsync(exercise) {
      val panel = this.panel(Val(program), StepSource.World(ProgramSource.Fixed(program), WorldSource.RunStart(exercise.elementId)))
      val close = mount(panel)
      val root = panel.ref
      (for {
        _ <- pollUntil(find(root, ".step-navigator__position") == "2 / 2", root.textContent)
        _ = assertEquals(find(root, ".step-panel__caption"), "move()")
        _ = assert(find(root, ".step-panel__problem").startsWith(words(InteractionEditorLabel.RobotWorld("Stopped"))), root.textContent)
        _ = click(root, "First")
        _ = assertEquals(find(root, ".step-panel__caption"), words(InteractionEditorLabel.RobotWorld("Start")))
      } yield ()).andThen(_ => close())
    }
  }
}
