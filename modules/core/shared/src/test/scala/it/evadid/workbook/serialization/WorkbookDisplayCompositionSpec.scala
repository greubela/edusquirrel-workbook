package it.evadid.workbook.serialization

import it.evadid.workbook.abstractions.ElementId

import it.evadid.workbook.elements.display.TwoColumnPanel
import it.evadid.workbook.elements.structure.ExerciseGroup
import it.evadid.workbook.interactions.basic.TextInteraction
import munit.FunSuite

class WorkbookDisplayCompositionSpec extends FunSuite {
  test("nested display compositions preserve child order and discover interactions") {
    val left = TextInteraction(ElementId("left"))
    val right = TextInteraction(ElementId("right"))
    val panel = TwoColumnPanel(ElementId("columns"), left, right)
    val group = ExerciseGroup(ElementId("group"), List(panel))
    assertEquals(panel.childrenOfThisElement, List(left, right))
    assertEquals(group.allChildrenFullSubtree, List(panel, left, right))
    assertEquals(group.allInteractionsInThisInstance, List(left, right))
    assertEquals(TwoColumnPanel.factory.idsRequiredForDeserialization(panel.toSerialized), Right(Set(ElementId("left"), ElementId("right"))))
    assertEquals(ExerciseGroup.factory.idsRequiredForDeserialization(group.toSerialized), Right(Set(ElementId("columns"))))
  }

  test("an empty exercise group has no children or serialization dependencies") {
    val group = ExerciseGroup(ElementId("empty"), Nil)
    assertEquals(group.allChildrenFullSubtree, Nil)
    assertEquals(group.allInteractionsInThisInstance, Nil)
    assertEquals(ExerciseGroup.factory.idsRequiredForDeserialization(group.toSerialized), Right(Set.empty[ElementId]))
  }
}
