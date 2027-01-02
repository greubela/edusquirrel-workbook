package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.core.util.browser.Polling.pollUntil
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.DerivedContentView
import it.evadid.workbook.abstractions.ElementId

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{English, Java}
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContentId}
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp.fullInfo
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.webElements.editor.code.eva.EvaEditorConfig
import it.evadid.homepage.workbook.htmlRenderer.HtmlRenderFactory
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.ProgrammingExerciseLine
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.interactions.programming.{ProgrammingEditorConfig, ProgrammingExercise, ProgrammingExerciseStage, ProgrammingGraders}
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.workbook.session.{AllWorkbookInfo, WorkbookConfig}
import it.evadid.workbook.sync.UpdateImportance

import scala.concurrent.ExecutionContext

/** Stages of one programming exercise (docs/architecture/programming-exercise-stages.md) render as lines of their own over one answer. */
class ProgrammingExerciseStageRendererSpec extends EditorDomSuite {
  private given ExecutionContext = ExecutionContext.global

  private val previousWorkbook = Var(Option.empty[AllWorkbookInfo])

  override def beforeEach(context: BeforeEach): Unit = previousWorkbook.set(fullInfo.homepageInfoNow().workbookInfo)

  override def afterEach(context: AfterEach): Unit = fullInfo.workbookNavigationControl.changeWorkbook(previousWorkbook.now())

  private def text(id: String) = LanguageMapContentId(s"test/$id")

  private val tests = Seq("first", "second").map(id => ProgrammingUnitTestGrader(id, s"""assert run_function("$id", [])["value"] == 1""", sharedProgram = true))
  private val exercise = ProgrammingExercise(ElementId("staged-exercise"), ProgrammingState.fromRaw("public class Staged {\n}\n", Java),
    ProgrammingEditorConfig.java, ProgrammingGraders(tests))
  private val stages = Seq(ProgrammingExerciseStage(ElementId("stage-first"), exercise, text("first"), Seq("first")),
    ProgrammingExerciseStage(ElementId("stage-both"), exercise, text("both"), Seq("first", "second")))

  test("each stage's line shows the one shared answer, and its editor lists only the stage's checks") {
    val section = WorkbookSection(ElementId("staged"), WorkbookSection.WorkbookSectionMetadata(text("section")), stages)
    val workbook = Workbook(WorkbookId("staged"), Workbook.WorkbookMetadata(Set.empty, Set.empty, text("title"), LanguageConfig(Seq(English))), Seq(section))
    assertEquals(workbook.continuingTasks, Set(stages(1).elementId), "only the later stage continues the program")
    fullInfo.workbookNavigationControl.changeWorkbook(Some(AllWorkbookInfo(workbook, WorkbookConfig(Some(section)), Map.empty)))
    val lines = stages.map(stage => HtmlRenderFactory.render(fullInfo, stage).getDomElement())
    val closeLines = lines.map(mount)
    fullInfo.interactions.setStateFromUserInteraction(exercise,
      ProgrammingState.fromRaw("public class Staged {\n  static int sharedMarker() {\n    return 1;\n  }\n}\n", Java), UpdateImportance.MAJOR)
    pollUntil(lines.forall(_.ref.textContent.contains("sharedMarker")), lines.map(_.ref.textContent).mkString(" | ")).map { _ =>
      stages.foreach { stage =>
        val side = ProgrammingExerciseLine.editor(fullInfo, stage.part, fullInfo.interactions.boundVar(exercise, UpdateImportance.MAJOR),
          EvaEditorConfig(enabledLanguages = Seq(Java)), Some(stage.instructionText), Nil, DerivedContentView.Sources(fullInfo)).sidePanel
        val closeSide = mount(side)
        // The Test tab comes first and shows a dot per test.
        try assertEquals(side.ref.querySelectorAll(".editor-side-panel__tabs button[aria-pressed]").length, stage.part.graders.size, stage.elementId)
        finally closeSide()
      }
      assertEquals(stages.map(_.part.graders.size), Seq(stages.head.part.graders.size, stages.head.part.graders.size + 1))
    }.andThen(_ => closeLines.foreach(_()))
  }

  test("a programming line's Code row offers the downloads and the editor") {
    val section = WorkbookSection(ElementId("coded"), WorkbookSection.WorkbookSectionMetadata(text("section")), Seq(exercise))
    val workbook = Workbook(WorkbookId("coded"), Workbook.WorkbookMetadata(Set.empty, Set.empty, text("title"), LanguageConfig(Seq(English))), Seq(section))
    fullInfo.workbookNavigationControl.changeWorkbook(Some(AllWorkbookInfo(workbook, WorkbookConfig(Some(section)), Map.empty)))
    val line = HtmlRenderFactory.render(fullInfo, exercise).getDomElement()
    val close = mount(line)
    try {
      val rows = line.ref.querySelectorAll(".interaction-rail__entry")
      assertEquals((0 until rows.length).map(rows(_).getAttribute("data-row")), Seq("test", "code", "sync", "history"))
      assertEquals(line.ref.querySelectorAll(".interaction-drawer .code-transfers").length, 0, "a closed row builds no columns")
      line.ref.querySelector(".interaction-rail__entry[data-row='code']").asInstanceOf[org.scalajs.dom.html.Button].click()
      assertEquals(line.ref.querySelectorAll(".interaction-drawer .code-transfers .project-downloads__language").length, 1)
      assertEquals(line.ref.querySelectorAll(".interaction-drawer .interaction-drawer__column button").length >= 2, true)
    } finally close()
  }
}
