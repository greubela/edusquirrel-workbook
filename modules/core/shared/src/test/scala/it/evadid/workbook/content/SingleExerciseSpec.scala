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
    else Seq(WorkbookRegister.named(page).map(_.factory()).getOrElse(fail(s"$page has no page")))

  test("every exercise of a workbook that has an editor page opens on its own there by its address, nothing else does") {
    (WorkbookRegister.pages.map(_._1) :+ ShapeOfTheDay.page).foreach(page => workbooks(page).foreach { factory =>
      val workbook = factory.createWorkbook
      val workbookId = workbook.workbookId
      val exercises = workbook.allInteractionsInThisInstance.flatMap(SingleExercise.Opened.of)
      // Teachers hand out the turtle workbooks' exercises one by one.
      if Seq("monks", "embroidery").contains(page) then assert(exercises.nonEmpty, s"$workbookId has no exercise that opens on its own")
      // `find` builds the whole workbook on every call: it is asked once per workbook, and the rule it applies to that
      // workbook (`exerciseIn`) for every element.
      exercises.foreach { opened =>
        val exercise = opened.interaction
        val address = SingleExercise.addressOf(workbookId, exercise, later).getOrElse(fail(exercise.elementId.text))
        assertEquals(address, Address(opened.editor, page, exercise.elementId))
        val found = SingleExercise.exerciseIn(workbook, Address.fromQuery(opened.editor, Map("workbook" -> page, "exercise" -> exercise.elementId.text).get).get, later)
        assertEquals(found.map(_._2), Some(opened))
        assert(found.exists(_._1.allInteractionsInThisInstance.contains(exercise)), address)
      }
      exercises.headOption.foreach { first =>
        val found = SingleExercise.find(Address(first.editor, page, first.interaction.elementId), later)
        assertEquals(found.map(_.exercise), Some(first))
        assertEquals(found.map(_.workbook.loadedWorkbook.workbookId), Some(workbookId))
        val elsewhere = SiteEditor.values.find(_ != first.editor).getOrElse(fail("only one editor page"))
        assertEquals(SingleExercise.exerciseIn(workbook, Address(elsewhere, page, first.interaction.elementId), later), None,
          s"${first.interaction.elementId.text} on $elsewhere")
      }
      val other = workbook.allInteractionsInThisInstance.filterNot(element => exercises.exists(_.interaction == element))
      other.foreach { element =>
        assertEquals(SingleExercise.exerciseIn(workbook, Address(SiteEditor.Eva, page, element.elementId), later), None, element.elementId.text)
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
