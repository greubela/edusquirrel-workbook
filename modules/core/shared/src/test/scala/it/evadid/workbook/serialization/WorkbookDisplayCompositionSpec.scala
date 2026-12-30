package it.evadid.workbook.serialization

import it.evadid.workbook.abstractions.ElementId

import it.evadid.workbook.elements.display.ColumnPanel
import it.evadid.workbook.elements.structure.ExerciseGroup
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.core.datastructures.language.LanguageMapContentId
import munit.FunSuite

class WorkbookDisplayCompositionSpec extends FunSuite {
  test("nested display compositions preserve child order and discover interactions") {
    val left = TextInteraction(ElementId("left"))
    val right = TextInteraction(ElementId("right"))
    val panel = ColumnPanel(ElementId("columns"), List(left, right))
    val group = ExerciseGroup(ElementId("group"), List(panel))
    assertEquals(panel.childrenOfThisElement, List(left, right))
    assertEquals(group.allChildrenFullSubtree, List(panel, left, right))
    assertEquals(group.allInteractionsInThisInstance, List(left, right))
    assertEquals(ColumnPanel.factory.idsRequiredForDeserialization(panel.toSerialized), Right(Set(ElementId("left"), ElementId("right"))))
    assertEquals(ExerciseGroup.factory.idsRequiredForDeserialization(group.toSerialized), Right(Set(ElementId("columns"))))
  }

  test("a column panel keeps the labelled arrows between its columns and rejects one outside them") {
    val columns = List("plain", "shifted", "cipher").map(id => TextInteraction(ElementId(id)))
    val panel = ColumnPanel(ElementId("chain"), columns, Map(1 -> LanguageMapContentId("test/aes")))
    assertEquals(columns.indices.map(panel.transitionAfter), Seq(None, Some(LanguageMapContentId("test/aes")), None))
    val parsed = WorkbookElementFactory.parseAllAsMap(panel.toSerialized :: columns.map(_.toSerialized))
    assertEquals(parsed(ElementId("chain")), panel)
    intercept[IllegalArgumentException](ColumnPanel(ElementId("chain"), columns, Map(2 -> LanguageMapContentId("test/aes"))))
  }

  test("an empty exercise group has no children or serialization dependencies") {
    val group = ExerciseGroup(ElementId("empty"), Nil)
    assertEquals(group.allChildrenFullSubtree, Nil)
    assertEquals(group.allInteractionsInThisInstance, Nil)
    assertEquals(ExerciseGroup.factory.idsRequiredForDeserialization(group.toSerialized), Right(Set.empty[ElementId]))
  }
}
