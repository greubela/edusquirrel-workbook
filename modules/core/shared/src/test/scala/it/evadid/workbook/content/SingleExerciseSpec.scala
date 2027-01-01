package it.evadid.workbook.content

import it.evadid.workbook.abstractions.ElementId

import it.evadid.workbook.content.SingleExercise.Address
import munit.FunSuite

class SingleExerciseSpec extends FunSuite {
  test("every exercise of a workbook that has an editor page opens on its own there by its address, nothing else does") {
    WorkbookRegister.pages.foreach { (page, factory) =>
      val workbook = factory().createWorkbook
      val workbookId = workbook.workbookId
      val exercises = workbook.allInteractionsInThisInstance.flatMap(SingleExercise.Opened.of)
      // Teachers hand out the turtle workbooks' exercises one by one.
      if Seq("monks", "embroidery").contains(page) then assert(exercises.nonEmpty, s"$workbookId has no exercise that opens on its own")
      // `find` builds the whole workbook on every call: it is asked once per workbook, and the rule it applies to that
      // workbook (`exerciseIn`) for every element.
      exercises.foreach { opened =>
        val exercise = opened.interaction
        val address = SingleExercise.addressOf(workbookId, exercise).getOrElse(fail(exercise.elementId.text))
        assertEquals(address, Address(opened.editor, page, exercise.elementId))
        val found = SingleExercise.exerciseIn(workbook, Address.fromQuery(opened.editor, Map("workbook" -> page, "exercise" -> exercise.elementId.text).get).get)
        assertEquals(found.map(_._2), Some(opened))
        assert(found.exists(_._1.allInteractionsInThisInstance.contains(exercise)), address)
      }
      exercises.headOption.foreach { first =>
        val found = SingleExercise.find(Address(first.editor, page, first.interaction.elementId))
        assertEquals(found.map(_.exercise), Some(first))
        assertEquals(found.map(_.workbook.loadedWorkbook.workbookId), Some(workbookId))
        val elsewhere = SiteEditor.values.find(_ != first.editor).getOrElse(fail("only one editor page"))
        assertEquals(SingleExercise.exerciseIn(workbook, Address(elsewhere, page, first.interaction.elementId)), None,
          s"${first.interaction.elementId.text} on $elsewhere")
      }
      val other = workbook.allInteractionsInThisInstance.filterNot(element => exercises.exists(_.interaction == element))
      other.foreach { element =>
        assertEquals(SingleExercise.exerciseIn(workbook, Address(SiteEditor.Eva, page, element.elementId)), None, element.elementId.text)
        assertEquals(SingleExercise.addressOf(workbookId, element), None, element.elementId.text)
      }
    }
    assertEquals(SingleExercise.find(Address(SiteEditor.Eva, "monks", ElementId("unknown"))), None)
    assertEquals(SingleExercise.find(Address(SiteEditor.Eva, "plant", ElementId("anything"))), None)
    assertEquals(Address.fromQuery(SiteEditor.Eva, Map("workbook" -> "monks").get), None)
  }

  test("an address shows the link to the workbook unless its query turns it off, and names the parameter only then") {
    def read(query: String) = Address.fromQuery(SiteEditor.Eva, query.drop(1).split('&').map(_.split('=')).map(pair => pair(0) -> pair(1)).toMap.get)

    val shown = Address(SiteEditor.Eva, "monks", ElementId("first"))
    val hidden = shown.copy(showsWorkbook = false)
    assertEquals(shown.query, "?workbook=monks&exercise=first")
    assertEquals(hidden.query, "?workbook=monks&exercise=first&showsWorkbook=false")
    assertEquals(Seq(shown, hidden).map(address => read(address.query)), Seq(Some(shown), Some(hidden)))
  }
}
