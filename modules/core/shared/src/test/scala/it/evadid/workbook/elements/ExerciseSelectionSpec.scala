package it.evadid.workbook.elements

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeTarget
import it.evadid.workbook.elements.structure.WorkbookLevel
import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContentId, MessageText}
import it.evadid.workbook.elements.DrawingSource.TargetOf
import it.evadid.workbook.elements.structure.ExerciseSelection.Choice
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.elements.structure.{ExerciseContainer, ExerciseSelection, Workbook, WorkbookSection}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.workbook.reports.InteractionProgress
import it.evadid.workbook.reports.InteractionProgress.*
import it.evadid.vm.state.ProgrammingState
import it.evadid.core.datastructures.language.AppLanguage.Python
import munit.FunSuite

class ExerciseSelectionSpec extends FunSuite {
  private def title(id: String) = LanguageMapContentId(s"test/$id")

  private def shape(id: String) = Choice(MessageText.Entry(title(id)),
    ProgrammingExercise.recreateTurtleShape(ElementId(id), ProgrammingState.fromRaw("from turtle import *\n\nforward(10)", Python), ShapeTarget.Drawing(TurtleGraphic.TurtleGraphicSvgString("M0,0 L10,0"))))

  private val shapes = ExerciseSelection(ElementId("shapes"), title("shapes"), 2, Seq(shape("a"), shape("b"), shape("c")))
  private val deepening = ExerciseSelection(ElementId("more"), title("more"), 0, Seq(shape("d"), Choice(MessageText.Entry(title("free")), ProgrammingExercise.free(ElementId("free")))))
  private val box = ExerciseContainer(ElementId("box"), title("box"), Seq(TextInteraction(ElementId("text"))))
  private val section = WorkbookSection(ElementId("main"), WorkbookSectionMetadata(title("main")), Seq(box, shapes, deepening))
  private val workbook = Workbook(WorkbookId("selection"), WorkbookMetadata(Set.empty, Set.empty, title("workbook"), LanguageConfig(List(English))), List(section))

  test("a selection is one numbered task of its section; an optional one is not required for the section") {
    assertEquals(section.tasks.map(_.elementId), Seq(ElementId("box"), ElementId("shapes"), ElementId("more")))
    assertEquals(section.requiredTasks.map(_.elementId), Seq(ElementId("box"), ElementId("shapes")))
    assertEquals(workbook.taskNumbers, Map(ElementId("box") -> "0.1", ElementId("shapes") -> "0.2", ElementId("more") -> "0.3"))
    assertEquals(section.selectionOf(shapes.choices(1).exercise).map(_.elementId), Some(ElementId("shapes")))
    assertEquals(section.selectionOf(box.containerContent.head), None)
    assertEquals(section.choiceOf(shapes.choices(1).exercise), Some((shapes, shapes.choices(1))))
    assertEquals(workbook.partsInReadingOrder(WorkbookLevel.default).map(_._2.element.elementId), Seq(ElementId("text"), ElementId("a"), ElementId("b"), ElementId("c"), ElementId("d"), ElementId("free")))
  }

  test("a selection is correct once `required` of its exercises are, an optional one once any is") {
    assertEquals(InteractionProgress.of(shapes, WorkbookLevel.default, Seq(NotInteracted, NotInteracted, NotInteracted)), NotInteracted)
    assertEquals(InteractionProgress.of(shapes, WorkbookLevel.default, Seq(Correct, Interacted, NotInteracted)), Interacted)
    assertEquals(InteractionProgress.of(shapes, WorkbookLevel.default, Seq(Correct, CorrectByAi, NotInteracted)), CorrectByAi)
    assertEquals(InteractionProgress.of(shapes, WorkbookLevel.default, Seq(Correct, CorrectByAi, Correct)), Correct)
    assertEquals(InteractionProgress.of(deepening, WorkbookLevel.default, Seq(NotInteracted, NotInteracted)), NotInteracted)
    assertEquals(InteractionProgress.of(deepening, WorkbookLevel.default, Seq(Interacted, Correct)), Correct)
    assertEquals(InteractionProgress.of(box, WorkbookLevel.default, Seq(Correct)), Correct)
  }

  test("a selection needs more until `required` exercises are correct; an optional one never") {
    assert(shapes.needsMore(Seq(Correct, Interacted, NotInteracted)))
    assert(!shapes.needsMore(Seq(Correct, CorrectByAi, NotInteracted)))
    assert(!deepening.needsMore(Seq(NotInteracted, NotInteracted)))
  }

  test("a selection offers editable exercises and requires no more of them than it offers") {
    intercept[IllegalArgumentException](ExerciseSelection(ElementId("none"), title("none"), 0, Seq.empty))
    intercept[IllegalArgumentException](ExerciseSelection(ElementId("too-many"), title("x"), 2, Seq(shape("e"))))
    intercept[IllegalArgumentException](ExerciseSelection(ElementId("read-only"), title("x"), 1,
      Seq(Choice(MessageText.Entry(title("explore")), ProgrammingExercise.exploreProject(ElementId("explore"), "x.xml")))))
  }
}
