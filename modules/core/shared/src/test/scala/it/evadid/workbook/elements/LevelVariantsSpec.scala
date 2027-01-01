package it.evadid.workbook.elements

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContentId}
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement}
import it.evadid.workbook.elements.structure.LevelVariants.Variant
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.WorkbookLevel.{Advanced, Entry}
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.elements.structure.*
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.reports.InteractionProgress
import it.evadid.workbook.reports.InteractionProgress.*
import munit.FunSuite

class LevelVariantsSpec extends FunSuite {
  private def title(id: String) = LanguageMapContentId(s"test/$id")
  private def box(id: String, interactions: String*) = ExerciseContainer(ElementId(id), title(id), interactions.map(name => TextInteraction(ElementId(name))))

  private val levels = LevelConfig(Seq(Entry, Advanced), default = Some(Entry))
  private val sensor = LevelVariants(ElementId("sensor"), Seq(Variant(Entry, box("order", "lines")), Variant(Advanced, box("write", "code", "test"))))
  private val section = WorkbookSection(ElementId("main"), WorkbookSectionMetadata(title("main")), Seq(box("intro", "name"), sensor))

  private def workbook(config: LevelConfig, task: WorkbookElement = sensor) = Workbook(WorkbookId("levels"),
    WorkbookMetadata(Set.empty, Set.empty, title("workbook"), LanguageConfig(List(English)), config),
    List(WorkbookSection(ElementId("main"), WorkbookSectionMetadata(title("main")), Seq(box("intro", "name"), task))))

  test("a task per level is one numbered task, whose parts and progress are the chosen level's variant's") {
    val opened = workbook(levels)
    assertEquals(section.tasks.map(_.elementId), Seq(ElementId("intro"), ElementId("sensor")))
    assertEquals(opened.taskNumbers.get(ElementId("sensor")), Some("0.2"))
    assertEquals(opened.taskNumbers.get(ElementId("write")), Some("0.2"), "each variant shows its task's number")
    assertEquals(opened.partsInReadingOrder(Entry).map(_._2.element.elementId.text), Seq("name", "lines"))
    assertEquals(opened.partsInReadingOrder(Advanced).map(_._2.element.elementId.text), Seq("name", "code", "test"))
    assertEquals(opened.partsOfAllLevels.map(_._2.element.elementId.text), Seq("name", "lines", "code", "test"))
    assertEquals(opened.taskSurveys.keySet.map(_.text), Set("intro", "write", "order"), "each variant's box has its own survey")
    assertEquals(opened.interactionsWithAnswers.map(_.keyForSerialization).distinct.size,
      opened.allInteractionsInThisInstance.size + opened.taskSurveys.size * 2, "surveys keep answers of their own and are no parts of the workbook")
    assertEquals(InteractionProgress.of(sensor, Advanced, Seq(Correct, Interacted)), Interacted)
    assertEquals(InteractionProgress.of(sensor, Entry, Seq(Correct)), Correct)
  }

  test("a workbook opens at the preferred level it offers, else its default, else the current one, else its first") {
    assertEquals(levels.opening(Entry, preferred = Some(Advanced)), Advanced)
    assertEquals(LevelConfig(Seq(Advanced)).opening(Entry, preferred = None), Advanced)
    assertEquals(levels.opening(Advanced, preferred = None), Entry)
    assertEquals(LevelConfig.none.opening(Advanced, preferred = Some(Entry)), Advanced)
  }

  test("each task per level offers exactly the workbook's levels, and only a workbook with levels has any") {
    workbook(levels)
    intercept[IllegalArgumentException](workbook(LevelConfig.none))
    intercept[IllegalArgumentException](workbook(LevelConfig(Seq(Entry))))
    intercept[IllegalArgumentException](LevelVariants(ElementId("twice"), Seq(Variant(Entry, box("a")), Variant(Entry, box("b")))))
    intercept[IllegalArgumentException](LevelConfig(Seq(Entry), default = Some(Advanced)))
  }
}
