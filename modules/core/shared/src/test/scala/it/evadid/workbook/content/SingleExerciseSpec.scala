package it.evadid.workbook.content

import it.evadid.workbook.abstractions.ElementId

import it.evadid.workbook.content.SingleExercise.Address
import it.evadid.workbook.elements.structure.ExerciseSelection
import it.evadid.workbook.interactions.programming.ProgrammingExercise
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

  test("the bar names an exercise of a selection by its card, any other by its section") {
    def titleOf(page: String, exercise: ElementId) = SingleExercise.find(Address(SiteEditor.Eva, page, exercise)).map(_.title)

    val selection = ShapeOfTheDay.createWorkbook.sections.flatMap(_.allChildrenFullSubtree).collectFirst { case s: ExerciseSelection => s }
      .getOrElse(fail("the shape of the day has no selection"))
    selection.choices.foreach(choice => assertEquals(titleOf(ShapeOfTheDay.page, choice.exercise.elementId), Some(choice.title)))
    val monks = WorkbookRegister.named("monks").getOrElse(fail("no monks workbook")).createWorkbook
    val (section, exercise) = monks.sections.iterator.flatMap(section => section.allInteractionsInThisInstance
      .collectFirst { case e: ProgrammingExercise if !e.editorConfig.readOnly && section.selectionOf(e).isEmpty => (section, e) }).nextOption()
      .getOrElse(fail("the monks workbook has no exercise for Eva"))
    assertEquals(titleOf("monks", exercise.elementId), Some(section.metadata.sectionTitle))
  }
}
