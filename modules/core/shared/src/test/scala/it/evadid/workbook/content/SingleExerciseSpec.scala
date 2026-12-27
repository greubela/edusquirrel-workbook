package it.evadid.workbook.content

import it.evadid.workbook.abstractions.ElementId

import it.evadid.workbook.content.SingleExercise.Address
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import munit.FunSuite

class SingleExerciseSpec extends FunSuite {
  test("every edited programming exercise of a listed workbook opens on its own by its address, nothing else does") {
    SingleExercise.workbooks.foreach { page =>
      val workbook = SiteRoute.workbookFactory(page).getOrElse(fail(s"$page is not in the catalogue")).createWorkbook
      val workbookId = workbook.workbookId
      val exercises = workbook.allInteractionsInThisInstance.collect { case exercise: ProgrammingExercise if !exercise.editorConfig.readOnly => exercise }
      assert(exercises.nonEmpty, workbookId)
      exercises.foreach { exercise =>
        val address = SingleExercise.addressOf(workbookId, exercise).getOrElse(fail(exercise.elementId.text))
        assertEquals(address, Address(page, exercise.elementId))
        val found = SingleExercise.find(Address.fromQuery(Map("workbook" -> page, "exercise" -> exercise.elementId.text).get).get)
        assertEquals(found.map(_.exercise), Some(exercise))
        assertEquals(found.map(_.workbook.loadedWorkbook.workbookId), Some(workbookId))
        assert(found.exists(_.section.allInteractionsInThisInstance.contains(exercise)), address)
      }
      val other = workbook.allInteractionsInThisInstance.filterNot(exercises.contains)
      other.foreach { element =>
        assertEquals(SingleExercise.find(Address(page, element.elementId)), None, element.elementId)
        assertEquals(SingleExercise.addressOf(workbookId, element), None, element.elementId)
      }
    }
    assertEquals(SingleExercise.find(Address("monks", ElementId("unknown"))), None)
    assertEquals(SingleExercise.find(Address("plant", ElementId("anything"))), None)
    assertEquals(Address.fromQuery(Map("workbook" -> "monks").get), None)
  }
}
