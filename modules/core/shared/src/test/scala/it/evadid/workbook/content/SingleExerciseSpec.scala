package it.evadid.workbook.content

import it.evadid.workbook.abstractions.ElementId

import it.evadid.workbook.content.SingleExercise.Address
import munit.FunSuite

import java.time.LocalDate

class SingleExerciseSpec extends FunSuite {
  /** A day by which every exercise of the shape of the day is due. */
  private val later = LocalDate.of(2100, 1, 1)

  /** The workbooks of `page`: the shape of the day's holds one exercise each. */
  private def workbooks(page: String): Seq[WorkbookFactory] =
    if page == ShapeOfTheDay.page then ShapeOfTheDay.schedule.values.toSeq.distinct.flatMap(ShapeOfTheDay.workbookWith)
    else Seq(SiteRoute.workbookFactory(page).getOrElse(fail(s"$page is not in the catalogue")))

  test("every exercise of a listed workbook that has an editor page opens on its own there by its address, nothing else does") {
    SingleExercise.workbooks.foreach(page => workbooks(page).foreach { factory =>
      val workbook = factory.createWorkbook
      val workbookId = workbook.workbookId
      val exercises = workbook.allInteractionsInThisInstance.flatMap(SingleExercise.Opened.of)
      assert(exercises.nonEmpty, workbookId)
      exercises.foreach { opened =>
        val exercise = opened.interaction
        val address = SingleExercise.addressOf(workbookId, exercise, later).getOrElse(fail(exercise.elementId.text))
        assertEquals(address, Address(opened.editor, page, exercise.elementId))
        val found = SingleExercise.find(Address.fromQuery(opened.editor, Map("workbook" -> page, "exercise" -> exercise.elementId.text).get).get, later)
        assertEquals(found.map(_.exercise), Some(opened))
        assertEquals(found.map(_.workbook.loadedWorkbook.workbookId), Some(workbookId))
        assert(found.exists(_.section.allInteractionsInThisInstance.contains(exercise)), address)
      }
      // Each lookup builds the workbook, so the wrong page is checked once per workbook.
      val first = exercises.head
      val elsewhere = SiteEditor.values.find(_ != first.editor).get
      assertEquals(SingleExercise.find(Address(elsewhere, page, first.interaction.elementId), later), None, s"${first.interaction.elementId.text} on $elsewhere")
      val other = workbook.allInteractionsInThisInstance.filterNot(element => exercises.exists(_.interaction == element))
      other.foreach { element =>
        assertEquals(SingleExercise.find(Address(SiteEditor.Eva, page, element.elementId), later), None, element.elementId.text)
        assertEquals(SingleExercise.addressOf(workbookId, element, later), None, element.elementId.text)
      }
    })
    assertEquals(SingleExercise.find(Address(SiteEditor.Eva, "monks", ElementId("unknown")), later), None)
    assertEquals(SingleExercise.find(Address(SiteEditor.Eva, "plant", ElementId("anything")), later), None)
    assertEquals(Address.fromQuery(SiteEditor.Eva, Map("workbook" -> "monks").get), None)
  }

  test("an exercise of the shape of the day opens only once its first day has come") {
    val (day, id) = ShapeOfTheDay.schedule.last
    val address = Address(SiteEditor.Eva, ShapeOfTheDay.page, id)
    assertEquals(SingleExercise.find(address, day.minusDays(1)), None)
    assertEquals(SingleExercise.find(address, day).map(_.exercise.interaction.elementId), Some(id))
  }
}
