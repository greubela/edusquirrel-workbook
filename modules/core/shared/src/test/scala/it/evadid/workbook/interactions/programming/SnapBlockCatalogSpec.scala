package it.evadid.workbook.interactions.programming

import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.vm.modules.RobotFunctionality
import it.evadid.vm.state.snap.SnapBlockCatalog
import it.evadid.vm.state.snap.SnapBlockCatalog.SnapInputKind
import munit.FunSuite

class SnapBlockCatalogSpec extends FunSuite {

  test("selectors are unique") {
    val selectors = SnapBlockCatalog.Primitives.map(_.snapSelector)
    assertEquals(selectors.distinct, selectors)
  }

  test("injected blocks have a spec with one default per slot") {
    SnapBlockCatalog.ExtraPrimitives.foreach { primitive =>
      primitive.extraSpec.foreach { spec =>
        assertEquals(spec.defaults.size, primitive.arity, clue = primitive.snapSelector)
        assert(spec.spec.nonEmpty, clue = primitive.snapSelector)
      }
    }
    assertEquals(SnapBlockCatalog.ExtraPrimitives.map(_.snapSelector).toSet, Set("backward", "home", "circle") ++
      RobotFunctionality.operations.map(_.snapSelector))
  }

  test("input kinds are complete and distinguish color from strings") {
    assertEquals(SnapBlockCatalog.primitiveBySnapSelector("setColor").inputKinds, List(SnapInputKind.Color))
    assertEquals(SnapBlockCatalog.primitiveBySnapSelector("gotoXY").arity, 2)
    assertEquals(SnapBlockCatalog.primitiveBySnapSelector("forward").arity, 1)
    assertEquals(SnapBlockCatalog.primitiveBySnapSelector("receiveGo").arity, 0)
    SnapBlockCatalog.Primitives.foreach { primitive =>
      assertEquals(primitive.inputKinds.size, primitive.arity, clue = primitive.snapSelector)
    }
  }

  test("catalog turtle arities match the turtle class methods") {
    SnapBlockCatalog.Primitives.flatMap(primitive => primitive.operation.map(primitive -> _)).foreach { (primitive, operation) =>
      TurtleOperations.libraryMethod(operation).foreach(method => assertEquals(primitive.arity, method.inputs.size, clue = primitive.snapSelector))
    }
  }

  test("palette catalogs and custom palette validation exclude embroidery entirely") {
    import it.evadid.vm.state.snap.{PaletteLayout, ProgrammingEditorPalette}
    val removed = List("runningStitch", "crossStitch", "beanStitch", "zigzagStitch", "ZStitch", "satinStitch",
      "tatamiStitch", "jumpStitch", "tieStitch", "trimStitch", "stopRunning")
    assert(!SnapBlockCatalog.PaletteTab.values.exists(_.toString == "Embroidery"))
    removed.foreach { selector =>
      assert(!SnapBlockCatalog.primitiveBySnapSelector.contains(selector), selector)
      intercept[IllegalArgumentException](ProgrammingEditorPalette.Custom(PaletteLayout.Mixed(List(selector))))
    }
  }
}
