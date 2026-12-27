package it.evadid.workbook.content

import it.evadid.workbook.abstractions.ElementId

import it.evadid.workbook.content.SingleExercise.Address
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import munit.FunSuite

import java.time.LocalDate

class SingleExerciseSpec extends FunSuite {
  /** A day by which every exercise of the shape of the day is due. */
  private val later = LocalDate.of(2100, 1, 1)

  /** The workbooks of `page`: the shape of the day's holds one exercise each. */
  private def workbooks(page: String): Seq[WorkbookFactory] =
    if page == ShapeOfTheDay.page then ShapeOfTheDay.schedule.values.toSeq.distinct.flatMap(ShapeOfTheDay.workbookWith)
    else Seq(SiteRoute.workbookFactory(page).getOrElse(fail(s"$page is not in the catalogue")))

  test("every edited programming exercise of a listed workbook opens on its own by its address, nothing else does") {
    SingleExercise.workbooks.foreach(page => workbooks(page).foreach { factory =>
      val workbook = factory.createWorkbook
      val workbookId = workbook.workbookId
      val exercises = workbook.allInteractionsInThisInstance.collect { case exercise: ProgrammingExercise if !exercise.editorConfig.readOnly => exercise }
      assert(exercises.nonEmpty, workbookId)
      exercises.foreach { exercise =>
        val address = SingleExercise.addressOf(workbookId, exercise, later).getOrElse(fail(exercise.elementId.text))
        assertEquals(address, Address(page, exercise.elementId))
        val found = SingleExercise.find(Address.fromQuery(Map("workbook" -> page, "exercise" -> exercise.elementId.text).get).get, later)
        assertEquals(found.map(_.exercise), Some(exercise))
        assertEquals(found.map(_.workbook.loadedWorkbook.workbookId), Some(workbookId))
        assert(found.exists(_.section.allInteractionsInThisInstance.contains(exercise)), address)
      }
      val other = workbook.allInteractionsInThisInstance.filterNot(exercises.contains)
      other.foreach { element =>
        assertEquals(SingleExercise.find(Address(page, element.elementId), later), None, element.elementId.text)
        assertEquals(SingleExercise.addressOf(workbookId, element, later), None, element.elementId.text)
      }
    })
    assertEquals(SingleExercise.find(Address("monks", ElementId("unknown")), later), None)
    assertEquals(SingleExercise.find(Address("plant", ElementId("anything")), later), None)
    assertEquals(Address.fromQuery(Map("workbook" -> "monks").get), None)
  }

  test("an exercise of the shape of the day opens only once its first day has come") {
    val (day, id) = ShapeOfTheDay.schedule.last
    val address = Address(ShapeOfTheDay.page, id)
    assertEquals(SingleExercise.find(address, day.minusDays(1)), None)
    assertEquals(SingleExercise.find(address, day).map(_.exercise.elementId), Some(id))
  }
}
