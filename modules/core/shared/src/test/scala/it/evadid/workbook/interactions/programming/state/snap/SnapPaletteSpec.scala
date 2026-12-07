package it.evadid.workbook.interactions.programming.state.snap

import it.evadid.vm.editing.tree.BeBlockLibrary
import it.evadid.workbook.interactions.programming.state.snap.SnapVocabulary.BlockCategory
import it.evadid.workbook.support.DesignDecision
import munit.FunSuite

/** Snap's palette categories: which category shows a block, in which order, and where program nodes belong. */
class SnapPaletteSpec extends FunSuite {
  private def statement(python: String) = BeBlockLibrary.statementFromPython(python)

  test("Snap's palette shows list, other and uncategorised blocks under Variables, which holds the creation buttons".tag(DesignDecision)) {
    val categories = Map("forward" -> BlockCategory.Motion, "list" -> BlockCategory.Lists, "custom" -> BlockCategory.Other,
      "stitch" -> BlockCategory.Embroidery, "mine" -> BlockCategory.Custom("mine"), "if" -> BlockCategory.Control)
    val grouped = SnapPalette.grouped(Seq("mine", "list", "if", "forward", "custom", "stitch", "unknown"), categories.get)
    assertEquals(grouped, Seq(BlockCategory.Motion -> Seq("forward"), BlockCategory.Control -> Seq("if"),
      BlockCategory.Variables -> Seq("list", "custom", "unknown"), BlockCategory.Embroidery -> Seq("stitch"),
      BlockCategory.Custom("mine") -> Seq("mine")))
    assertEquals(SnapPalette.grouped(Seq("forward"), categories.get, withVariables = true).map(_._1),
      Seq(BlockCategory.Motion, BlockCategory.Variables))
  }

  test("program nodes take the category of the Snap block they convert to".tag(DesignDecision)) {
    val expected = Seq("forward(10)" -> BlockCategory.Motion, "left(90)" -> BlockCategory.Motion, "penup()" -> BlockCategory.Pen,
      "if True:\n    pass" -> BlockCategory.Control, "while True:\n    pass" -> BlockCategory.Control,
      "for _ in range(4):\n    pass" -> BlockCategory.Control, "for item in [1, 2]:\n    pass" -> BlockCategory.Lists,
      "x = 1" -> BlockCategory.Variables, "print(1)" -> BlockCategory.Looks)
    assertEquals(expected.map((python, _) => python -> SnapPalette.categoryOf(statement(python))), expected)
  }

  test("a printing template is offered in the category of the value it shows".tag(DesignDecision)) {
    val offered = Seq("print(len(\"Hello\"))" -> BlockCategory.Operators, "print(random.randint(1, 6))" -> BlockCategory.Operators,
      "print(1)" -> BlockCategory.Looks)
    assertEquals(offered.map((python, _) => python -> SnapPalette.offeredIn(statement(python))), offered)
    val listLength = BeBlockLibrary.values.templates.map(_.statement).find(_.toString.contains("ListLength"))
    assertEquals(listLength.map(SnapPalette.offeredIn), Some(BlockCategory.Lists))
  }
}
