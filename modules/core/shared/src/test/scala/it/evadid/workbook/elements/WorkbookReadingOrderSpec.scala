package it.evadid.workbook.elements

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.elements.structure.WorkbookLevel
import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContentId}
import it.evadid.workbook.elements.display.TwoColumnPanel
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.elements.structure.{ExerciseContainer, SectionDependencies, Workbook, WorkbookSection}
import it.evadid.workbook.interactions.basic.TextInteraction
import munit.FunSuite

class WorkbookReadingOrderSpec extends FunSuite {
  private def title(id: String) = LanguageMapContentId(s"test/$id")

  private val intro = TextInteraction(ElementId("intro"))
  private val left = TextInteraction(ElementId("left"))
  private val right = TextInteraction(ElementId("right"))
  private val nestedAnswer = TextInteraction(ElementId("nested-answer"))
  private val nested = ExerciseContainer(ElementId("nested"), title("nested"), Seq(nestedAnswer))
  private val first = ExerciseContainer(ElementId("first"), title("first"), Seq(TwoColumnPanel(ElementId("panel"), left, right), nested))
  private val second = ExerciseContainer(ElementId("second"), title("second"), Seq.empty)
  private val main = WorkbookSection(ElementId("main"), WorkbookSectionMetadata(title("main")), Seq(intro, first, second))
  private val laterAnswer = TextInteraction(ElementId("later"))
  private val later = WorkbookSection(ElementId("later"), WorkbookSectionMetadata(title("later")),
    Seq(ExerciseContainer(ElementId("later-container"), title("later"), Seq(laterAnswer))))
  private val workbook = Workbook(WorkbookId("order"), WorkbookMetadata(Set.empty, Set.empty, title("workbook"), LanguageConfig(List(English))), List(main, later))

  test("a section lists its exercise containers in reading order, nested ones after their parent") {
    assertEquals(main.exerciseContainers.map(_.elementId), Seq(ElementId("first"), ElementId("nested"), ElementId("second")))
  }

  test("an element belongs to its innermost container") {
    assertEquals(main.containerOf(left).map(_.elementId), Some(ElementId("first")))
    assertEquals(main.containerOf(nestedAnswer).map(_.elementId), Some(ElementId("nested")))
    assertEquals(main.containerOf(intro), None)
  }

  test("graded parts follow the reading order across sections") {
    assertEquals(workbook.partsInReadingOrder(WorkbookLevel.default).map((section, part) => section.elementId -> part.element.elementId),
      Seq("main" -> "intro", "main" -> "left", "main" -> "right", "main" -> "nested-answer", "later" -> "later").map((section, part) => (ElementId(section), ElementId(part))))
  }

  test("a section's tasks are its outermost containers with interactions and the interactions outside containers") {
    assertEquals(main.tasks.map(_.elementId), Seq(ElementId("intro"), ElementId("first")))
    assertEquals(later.tasks.map(_.elementId), Seq(ElementId("later-container")))
  }

  test("sections are numbered from 0 and the containers among their tasks N.M, so every number names one task") {
    assertEquals(workbook.sectionNumbers, Map(ElementId("main") -> 0, ElementId("later") -> 1))
    assertEquals(workbook.taskNumbers, Map(ElementId("first") -> "0.1", ElementId("later-container") -> "1.1"))
  }

  test("sections depending on more than their predecessor form a graph in rows by depth; a plain chain or none is linear") {
    def section(id: String, required: WorkbookSection*) = WorkbookSection(ElementId(id), WorkbookSectionMetadata(title(id), required), Seq.empty)

    val a = section("a")
    val b = section("b", a)
    val c = WorkbookSection(ElementId("c"), WorkbookSectionMetadata(title("c"), Seq.empty, Seq(a)), Seq.empty)
    val d = section("d", b, c)
    val e = section("e", d)
    val graph = SectionDependencies(Seq(a, b, c, d, e))
    assert(!graph.isLinear)
    assertEquals(graph.rows.map(_.map(_.sectionId)), Seq(Seq(ElementId("a")), Seq(ElementId("b"), ElementId("c")), Seq(ElementId("d")), Seq(ElementId("e"))))
    assertEquals(graph.edges.filterNot(_.required), Seq(SectionDependencies.Edge(ElementId("a"), ElementId("c"), required = false)))

    val chain = Seq(section("x"), section("y", section("x")), section("z", section("y")))
    assert(SectionDependencies(chain).isLinear)
    assert(SectionDependencies(workbook.sections).isLinear)
  }
}
