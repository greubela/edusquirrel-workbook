package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.vm.naming.NamingStyle
import it.evadid.vm.state.snap.SnapBlockCatalog
import it.evadid.vm.state.snap.SnapBlockCatalog.SnapInputKind
import munit.FunSuite

class SnapBlockCatalogSpec extends FunSuite {

  test("selectors, canonical python names, and aliases are unique") {
    val selectors = SnapBlockCatalog.Primitives.map(_.snapSelector)
    assertEquals(selectors.distinct, selectors)
    val canonical = SnapBlockCatalog.Primitives.map(_.pythonName)
    assertEquals(canonical.distinct, canonical)
    val allNames = SnapBlockCatalog.Primitives.flatMap(_.allPythonNames)
    assertEquals(allNames.distinct, allNames)
  }

  test("canonical snap and python mappings are reversible") {
    SnapBlockCatalog.Primitives.foreach { primitive =>
      assertEquals(SnapBlockCatalog.pythonNameBySnapSelector(primitive.snapSelector), primitive.pythonName)
      assertEquals(SnapBlockCatalog.snapSelectorByPythonName(primitive.pythonName), primitive.snapSelector)
      assertEquals(SnapBlockCatalog.canonicalPythonName(primitive.snapSelector), primitive.pythonName)
      primitive.aliases.foreach { alias =>
        assertEquals(SnapBlockCatalog.snapSelectorByPythonName(alias), primitive.snapSelector)
        assertEquals(SnapBlockCatalog.primitiveByPythonName(alias), primitive)
      }
    }
  }

  test("injected blocks have a spec with one default per slot") {
    SnapBlockCatalog.ExtraPrimitives.foreach { primitive =>
      primitive.extraSpec.foreach { spec =>
        assertEquals(spec.defaults.size, primitive.arity, clue = primitive.snapSelector)
        assert(spec.spec.nonEmpty, clue = primitive.snapSelector)
      }
    }
    assertEquals(SnapBlockCatalog.ExtraPrimitives.map(_.snapSelector).toSet, Set("backward", "home", "circle"))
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
    val turtleClass = TurtleOperations.turtleClass
    turtleClass.methods.foreach { method =>
      val name = method.functionTypeInfo.displayName.getNameIn(English, NamingStyle.SnakeCase)
      SnapBlockCatalog.primitiveByPythonName.get(name).foreach { primitive =>
        assertEquals(primitive.arity, method.inputs.size, clue = name)
      }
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
