package it.evadid.workbook.elements

import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContentId}
import it.evadid.workbook.elements.display.TwoColumnPanel
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.elements.structure.{ExerciseContainer, Workbook, WorkbookSection}
import it.evadid.workbook.interactions.basic.TextInteraction
import munit.FunSuite

class WorkbookReadingOrderSpec extends FunSuite {
  private def title(id: String) = LanguageMapContentId(s"test/$id")

  private val intro = TextInteraction("intro")
  private val left = TextInteraction("left")
  private val right = TextInteraction("right")
  private val nestedAnswer = TextInteraction("nested-answer")
  private val nested = ExerciseContainer("nested", title("nested"), Seq(nestedAnswer))
  private val first = ExerciseContainer("first", title("first"), Seq(TwoColumnPanel("panel", left, right), nested))
  private val second = ExerciseContainer("second", title("second"), Seq.empty)
  private val main = WorkbookSection("main", WorkbookSectionMetadata(title("main")), Seq(intro, first, second))
  private val laterAnswer = TextInteraction("later")
  private val later = WorkbookSection("later", WorkbookSectionMetadata(title("later")),
    Seq(ExerciseContainer("later-container", title("later"), Seq(laterAnswer))))
  private val workbook = Workbook("order", WorkbookMetadata(Set.empty, Set.empty, title("workbook"), LanguageConfig(List(English))), List(main, later))

  test("a section lists its exercise containers in reading order, nested ones after their parent") {
    assertEquals(main.exerciseContainers.map(_.elementId), Seq("first", "nested", "second"))
  }

  test("an element belongs to its innermost container") {
    assertEquals(main.containerOf(left).map(_.elementId), Some("first"))
    assertEquals(main.containerOf(nestedAnswer).map(_.elementId), Some("nested"))
    assertEquals(main.containerOf(intro), None)
  }

  test("interactions follow the reading order across sections") {
    assertEquals(workbook.interactionsInReadingOrder.map((section, interaction) => section.elementId -> interaction.elementId),
      Seq("main" -> "intro", "main" -> "left", "main" -> "right", "main" -> "nested-answer", "later" -> "later"))
  }
}
