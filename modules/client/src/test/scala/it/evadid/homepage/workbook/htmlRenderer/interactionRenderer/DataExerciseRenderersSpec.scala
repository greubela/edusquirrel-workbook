package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer

import it.evadid.homepage.webElements.basic.LatestResultStatus
import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.core.util.browser.Polling.pollUntil
import it.evadid.vm.execution.ProgramValue

import it.evadid.workbook.interactions.programming.{ExerciseDataView, ProgrammingEditorConfig, ProgrammingExercise}

import it.evadid.core.datastructures.language.LanguageConfig

import it.evadid.workbook.session.{AllWorkbookInfo, WorkbookConfig}
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{English, Java, Python}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.elements.{ContentView, ProgramSource, WorkbookContent}
import it.evadid.workbook.elements.WorkbookContent.DerivedContent
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.DerivedContentView
import it.evadid.workbook.abstractions.{ElementId, InteractionEditorLabel}

import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp.fullInfo
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.workbook.htmlRenderer.DomElementCollection.DomElementSingle
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.{AtomarLineRendering, ElementCard}
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic.ProgramDataPreview
import it.evadid.homepage.webElements.editor.code.eva.program.PreviewRuns
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest}
import it.evadid.workbook.abstractions.feedback.FeedbackState
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic.HtmlProgrammingExerciseRenderer
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.ProgrammingExerciseLine
import it.evadid.homepage.webElements.editor.code.eva.EvaEditorConfig
import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import org.scalajs.dom

import scala.concurrent.{ExecutionContext, Promise}
import it.evadid.vm.execution.data.SudokuGrid
import it.evadid.workbook.reports.GradedPart

class DataExerciseRenderersSpec extends EditorDomSuite {
  private given ExecutionContext = ExecutionContext.global

  private val previousWorkbook = Var(Option.empty[AllWorkbookInfo])

  override def beforeEach(context: BeforeEach): Unit = previousWorkbook.set(fullInfo.homepageInfoNow().workbookInfo)

  override def afterEach(context: AfterEach): Unit = fullInfo.workbookNavigationControl.changeWorkbook(previousWorkbook.now())

  private def load(elements: WorkbookElement*): Unit = {
    val section = WorkbookSection(ElementId("data-tests"), WorkbookSection.WorkbookSectionMetadata(LanguageMapContentId("test/section")), elements)
    val workbook = Workbook(WorkbookId("data-tests"), Workbook.WorkbookMetadata(Set.empty, Set.empty, LanguageMapContentId("test/title"), LanguageConfig(Seq(English))), Seq(section))
    fullInfo.workbookNavigationControl.changeWorkbook(Some(AllWorkbookInfo(workbook, WorkbookConfig(Some(section)), Map.empty)))
  }

  private val runs = PreviewRuns.unrecorded(ExecutionContextInformation.default)

  private def text(id: LanguageMapContentId): Signal[String] = Val(Map("programdata-failed" -> "Failed:").getOrElse(id.entryKey, id.entryKey))

  private def all(root: dom.Element, selector: String): Seq[String] =
    (0 until root.querySelectorAll(selector).length).map(root.querySelectorAll(selector)(_).textContent)

  private def java(main: String, methods: String = "") =
    ProgrammingState.fromRaw(s"public class Main {\n$methods\n  public static void main(String[] args) {\n    $main\n  }\n}", Java)

  private def numbers(values: Int*) = ProgramValue.NumberList(values)

  private def number(value: Int) = ProgramValue.Number(value)

  private val status = LatestResultStatus.Labels(Val("updating"), Val("outdated: _"), Val("none yet: _"), Val(_.technical))

  private val swapMethod = "  static void tausche(java.util.List<Integer> liste, int i, int j) {\n    int merke = liste.get(i);\n" +
    "    liste.set(i, liste.get(j));\n    liste.set(j, merke);\n  }"
  private val swapView = ExerciseDataView.NumberList("tausche", Seq(numbers(9, 3, 7, 1, 5), number(0), number(1)))

  test("the data preview shows the list after the exercise's call") {
    val state: Var[ProgrammingState] = Var(java("", swapMethod))
    val preview = new ProgramDataPreview(state.signal, swapView, runs, text, status).getDomElement()
    val close = mount(preview)
    pollUntil(all(preview.ref, ".program-data-list__value") == Seq("3", "9", "7", "1", "5"), preview.ref.textContent)
      .andThen(_ => close())
  }

  test("the sudoku preview distinguishes givens, placed numbers and empty cells") {
    val state: Var[ProgrammingState] = Var(java("", "  static void setze(java.util.List<Integer> feld) {\n    feld.set(2, 4);\n  }"))
    val sudoku = ExerciseDataView.Sudoku("setze", Seq(ProgramValue.NumberList(
      SudokuGrid.default.cells)))
    val preview = new ProgramDataPreview(state.signal, sudoku, runs, text, status).getDomElement()
    val close = mount(preview)
    pollUntil(preview.ref.querySelectorAll(".program-data-sudoku__cell--placed").length == 1, preview.ref.textContent).map { _ =>
      assertEquals(preview.ref.querySelectorAll(".program-data-sudoku td").length, 81)
      assertEquals(preview.ref.querySelectorAll(".program-data-sudoku__cell--given").length, 78)
      assertEquals(all(preview.ref, ".program-data-sudoku__cell--placed"), Seq("4"))
      assertEquals(all(preview.ref, ".program-data-sudoku td").count(_.isEmpty), 2)
    }.andThen(_ => close())
  }

  test("the data preview explains failed runs, also of programs that cannot be read (they stop where reached, D7)") {
    val state: Var[ProgrammingState] = Var(java("", "  static void tausche(java.util.List<Integer> liste, int i, int j) {\n    liste.get(99);\n  }"))
    val preview = new ProgramDataPreview(state.signal, swapView, runs, text, status).getDomElement()
    val close = mount(preview)
    (for {
      _ <- pollUntil(all(preview.ref, ".program-data-preview__problem").exists(_.startsWith("Failed:")), preview.ref.textContent)
      _ = assertEquals(all(preview.ref, ".program-data-list__value").size, 5, "the data stays visible")
      _ = state.set(ProgrammingState.fromRaw("public class Main { void broken( }", Java))
      _ <- pollUntil(all(preview.ref, ".program-data-preview__problem").exists(problem => problem.startsWith("Failed:") &&
        problem.contains("does not define tausche")), preview.ref.textContent)
    } yield ()).andThen(_ => close())
  }

  test("full Java data exercises show the data with the task in its tab beside the editor instead of the drawing") {
    val element = ProgrammingExercise.java(ElementId("java-data"), instructionText = Some(LanguageMapContentId("test/task")), dataView = Some(swapView))
    load(element)
    val state: Var[ProgrammingState] = Var(java("", swapMethod))
    val side = HtmlProgrammingExerciseRenderer.editor(fullInfo, element, state).sidePanel
    val close = mount(side)
    try {
      val taskTab = side.ref.querySelector("[role=tab][id$='-task']").asInstanceOf[org.scalajs.dom.html.Button]
      assertEquals(taskTab.getAttribute("aria-selected"), "false", "the editor opens on the tab after the task")
      taskTab.click()
      assert(side.ref.querySelector(".program-data-preview") != null)
      assert(side.ref.textContent.toLowerCase.contains("editor-sidepanelinstructiontitle"), "the task card is shown")
      assert(side.ref.textContent.toLowerCase.contains("programdata-title"), side.ref.textContent)
      assert(!side.ref.textContent.toLowerCase.contains("drawtitle"))
    } finally close()
  }

  test("full Java exercises without a data view or shape grader do not invent a drawing panel") {
    val element = ProgrammingExercise.java(ElementId("java-drawing"))
    load(element)
    val side = HtmlProgrammingExerciseRenderer.editor(fullInfo, element, Var(java(""))).sidePanel
    val close = mount(side)
    try {
      assert(!side.ref.textContent.toLowerCase.contains("drawtitle"), side.ref.textContent)
      assert(side.ref.querySelector(".program-data-preview") == null)
      assert(side.ref.querySelector("[role=tab][id$='-task']") == null, "no task tab without a task")
    } finally close()
  }

  private val sortExercise = ProgrammingExercise.sortList(ElementId("sort-renderer"), ProgrammingState.fromRaw("def sortiere(liste: list[int]):\n    merke = liste[0]\n    liste[0] = liste[1]\n    liste[1] = merke\n", Python),
    "sortiere", exampleList = Seq(2, 1, 3), testLists = Seq(Seq(2, 1), Seq(3, 1, 2)))

  test("the sort exercise overview shows the replay of the example list and one result row per test list") {
    load(sortExercise)
    val element = HtmlProgrammingExerciseRenderer.renderAppElement(fullInfo, sortExercise).getDomElement()
    val close = mount(element)
    pollUntil(all(element.ref, ".step-navigator__position") == Seq("0 / 1"), element.ref.textContent).map { _ =>
      assert(element.ref.querySelector(".interaction-rail__entry[data-row='test']") != null, "the line's rail offers the check")
      val side = HtmlProgrammingExerciseRenderer.editor(fullInfo, sortExercise, Var(sortExercise.initProgram)).sidePanel
      val closeSide = mount(side)
      try assertEquals(side.ref.querySelectorAll(".editor-side-panel__tabs button[aria-pressed]").length, sortExercise.gradingElements.size,
        "one test per test list and the permissions check")
      finally closeSide()
      assertEquals(all(element.ref, ".sort-bar__value"), Seq("2", "1", "3"), "the replay starts with the example list")
      val answer = fullInfo.interactions.answerSignal(sortExercise).now()
      assert(fullInfo.interactions.feedback(sortExercise).getCurrentStateOfAnnotation(AnnotationFormat.ProgramRunFormat, answer,
        AnnotationRequest.Run(sortExercise.dataView.get.run)).isInstanceOf[FeedbackState.Ended[?]],
        "the replay is the answer's recorded run of the example call")
    }.andThen(_ => close())
  }

  test("the editor side modules replay sorting and turtle drawings") {
    load(sortExercise)
    val sortCard = ElementCard.derived(DerivedContentView.Sources(fullInfo, Some(sortExercise -> Val(sortExercise.initProgram))),
      sortExercise.sidePreviews.head).getDomElement()
    val turtleCard = ElementCard.derived(DerivedContentView.Sources(fullInfo, analyzer = it.evadid.homepage.control.analysis.LocalWorker.analyzer()),
      DerivedContent(WorkbookContent(InteractionEditorLabel.TurtleSteps("Title")), ContentView.Steps(ProgramSource.Fixed(
        ProgrammingState.fromRaw("forward(10)\nright(90)\n", Python, ProgrammingExercise.defaultDependencies))))).getDomElement()
    val close = mount(div(sortCard, turtleCard))
    (for {
      _ <- pollUntil(all(sortCard.ref, ".step-navigator__position") == Seq("0 / 1"), sortCard.ref.textContent)
      _ <- pollUntil(all(turtleCard.ref, ".step-navigator__position") == Seq("0 / 2"), turtleCard.ref.textContent)
    } yield {
      assert(sortCard.ref.querySelector(".sort-step-panel") != null && turtleCard.ref.querySelector(".turtle-step-panel") != null)
    }).andThen(_ => close())
  }

  test("the rail offers the Test row only for interactions with graders") {
    val plain = TextInteraction(ElementId("plain-text"))
    load(plain, sortExercise)
    val graded = AtomarLineRendering.basicLine(fullInfo, sortExercise, DomElementSingle(div("content"))).getDomElement()
    val ungraded = AtomarLineRendering.basicLine(fullInfo, plain, DomElementSingle(div("content"))).getDomElement()
    val close = mount(div(graded, ungraded))
    try {
      assertEquals(graded.ref.querySelectorAll(".interaction-rail__entry[data-row='test']").length, 1)
      assertEquals(ungraded.ref.querySelectorAll(".interaction-rail__entry[data-row='test']").length, 0)
      assertEquals(ungraded.ref.querySelectorAll(".interaction-rail__entry").length, 2, "Sync and Verlauf")
    } finally close()
  }
  test("read-only inline projects load even when their Future completes before mounting") {
    val source = java("System.out.println(7);")
    val exercise = ProgrammingExercise(ElementId("inline-read-only"), source,
      ProgrammingEditorConfig.java.copy(readOnly = true))
    load(exercise)
    val view = HtmlProgrammingExerciseRenderer.renderAppElement(fullInfo, exercise).getDomElement()
    val ready = Promise[Unit]()
    scala.scalajs.js.timers.setTimeout(20)(ready.success(()))
    ready.future.flatMap { _ =>
      val close = mount(view)
      pollUntil(view.ref.querySelector(".code-mirror-display__fallback") != null, view.ref.textContent).map { _ =>
        assert(view.ref.textContent.contains("println"), view.ref.textContent)
        assertEquals(view.ref.querySelectorAll(".feedback-action--primary").length, 0, "read-only exploration is ungraded")
        assertEquals(view.ref.querySelectorAll("textarea").length, 0)
        assertEquals(exercise.defaultValue, source)
      }.andThen(_ => close())
    }
  }

}
