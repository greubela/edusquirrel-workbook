package it.evadid.workbook.content

import it.evadid.workbook.content.SingleExercise.Address
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import munit.FunSuite

class SingleExerciseSpec extends FunSuite {
  test("every programming exercise of a listed workbook opens on its own by its address, nothing else does") {
    SingleExercise.workbookIds.foreach { workbookId =>
      val workbook = DigitalWorkbookCatalog.factory(workbookId).getOrElse(fail(s"$workbookId is not in the catalogue")).createWorkbook
      val exercises = workbook.allInteractionsInThisInstance.collect { case exercise: ProgrammingExercise => exercise }
      assert(exercises.nonEmpty, workbookId)
      exercises.foreach { exercise =>
        val address = SingleExercise.addressOf(workbookId, exercise).getOrElse(fail(exercise.elementId))
        val found = SingleExercise.find(Address.fromQuery(Map("workbook" -> workbookId, "exercise" -> exercise.elementId).get).get)
        assertEquals(found.map(_.exercise), Some(exercise))
        assertEquals(found.map(_.workbook.loadedWorkbook.workbookId), Some(workbookId))
        assert(found.exists(_.section.allInteractionsInThisInstance.contains(exercise)), address)
      }
      val other = workbook.allInteractionsInThisInstance.filterNot(_.isInstanceOf[ProgrammingExercise])
      other.foreach(element => assertEquals(SingleExercise.find(Address(workbookId, element.elementId)), None, element.elementId))
    }
    assertEquals(SingleExercise.find(Address("MonksWorkbook", "unknown")), None)
    assertEquals(SingleExercise.find(Address("PlantWorkshop", "anything")), None)
    assertEquals(Address.fromQuery(Map("workbook" -> "MonksWorkbook").get), None)
  }
}
