package it.evadid.homepage.webElements.editor.code.snap

import it.evadid.workbook.abstractions.ElementId

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.state.snap.{PaletteLayout, ProgrammingEditorPalette, SnapPaletteCatalog}
import munit.FunSuite

class SnapCodeEditorConfigSpec extends FunSuite {

  test("PythonCompatibleSnapCategories lists only Python-safe tabs in order") {
    val tabs = SnapCodeEditorConfig.PythonCompatibleSnapCategories
    assertEquals(tabs.map(_.name), List("Motion", "Pen", "Control", "Operators", "Variables"))
  }

  test("PythonCompatibleSnapCategories uses explicit block lists, not native categories") {
    val tabs = SnapCodeEditorConfig.PythonCompatibleSnapCategories
    assert(tabs.forall(!_.useNativeCategory))
    assert(tabs.forall(tab => tab.selectableElements.nonEmpty || tab.includeMakeBlockButton || tab.includeVariableControls))
  }

  test("PythonCompatibleSnapCategories is derived from SnapPaletteCatalog") {
    val tabs = SnapCodeEditorConfig.PythonCompatibleSnapCategories
    assertEquals(
      tabs.map(_.selectableElements.map(_.id)),
      SnapPaletteCatalog.TabOrder.map(SnapPaletteCatalog.selectorsForTab)
    )
    assertEquals(SnapCodeEditorConfig.pythonCompatibleBlockSelectors, SnapPaletteCatalog.pythonCompatibleSelectorSet)
    val selectors = SnapCodeEditorConfig.pythonCompatibleBlockSelectors
    List("turnLeft", "setColor", "doFor", "reportVariadicSum", "circle", "home", "backward")
      .foreach(selector => assert(selectors.contains(selector), selector))
  }

  test("PythonCompatibleTesting wires the filtered palette into the editor config") {
    val config = SnapCodeEditorConfig.PythonCompatibleTesting
    assertEquals(config.libraryTabs, SnapCodeEditorConfig.PythonCompatibleSnapCategories)
    assertEquals(config.parts, SnapCodeEditorConfig.Testing.parts)
  }

  test("Variables tab enables Snap variable controls and make-block") {
    val variablesTab = SnapCodeEditorConfig.PythonCompatibleSnapCategories.find(_.name == "Variables").get
    assert(variablesTab.includeVariableControls)
    assert(variablesTab.includeMakeBlockButton)
  }

  test("mixedTab builds a non-native tab with the given blocks") {
    val blocks = List(
      LibraryBlock("forward", "", BeExpression.pass),
      LibraryBlock("doRepeat", "", BeExpression.pass)
    )
    val tab = SnapCodeEditorConfig.mixedTab("blocks", "Blocks", blocks)
    assertEquals(tab.id, "blocks")
    assertEquals(tab.name, "Blocks")
    assertEquals(tab.selectableElements.map(_.id), List("forward", "doRepeat"))
    assert(!tab.useNativeCategory)
    assert(!tab.includeVariableControls)
  }

  test("flattenToMixedTab preserves order and ORs includeVariableControls") {
    val motion = SnapCodeEditorConfig.PythonCompatibleSnapCategories.find(_.name == "Motion").get
    val variables = SnapCodeEditorConfig.PythonCompatibleSnapCategories.find(_.name == "Variables").get
    val flat = SnapCodeEditorConfig.flattenToMixedTab("all", "All", List(motion, variables))
    assertEquals(
      flat.selectableElements.map(_.id),
      motion.selectableElements.map(_.id) ++ variables.selectableElements.map(_.id)
    )
    assert(flat.includeVariableControls)
    assert(flat.includeMakeBlockButton)
    assert(!flat.useNativeCategory)
  }

  test("BeginnerTurtleCategories is a single mixed Blocks tab") {
    val tabs = SnapCodeEditorConfig.BeginnerTurtleCategories
    assertEquals(tabs.map(_.name), List("Blocks"))
    assertEquals(tabs.map(_.id), List("blocks"))
    assert(tabs.forall(!_.useNativeCategory))
    assert(tabs.forall(!_.includeVariableControls))
  }

  test("BeginnerTurtleCategories exposes exactly the nine beginner selectors") {
    val selectors = SnapCodeEditorConfig.beginnerTurtleBlockSelectors
    assertEquals(selectors, Set("forward", "turn", "gotoXY", "setHeading", "clear", "down", "up", "receiveGo", "doRepeat"))
    assert(selectors.subsetOf(SnapCodeEditorConfig.pythonCompatibleBlockSelectors))
  }

  test("BeginnerTurtleTesting wires the mixed palette and hides category buttons") {
    val config = SnapCodeEditorConfig.BeginnerTurtleTesting
    assertEquals(config.libraryTabs, SnapCodeEditorConfig.BeginnerTurtleCategories)
    assertEquals(config.parts, SnapCodeEditorConfig.Testing.parts.copy(libraryCategories = false))
    assert(!config.parts.libraryCategories)
  }
  test("every exercise palette uses its shared layout") {
    List(ProgrammingEditorPalette.Default, ProgrammingEditorPalette.PythonCompatibleSnap,
      ProgrammingEditorPalette.BeginnerTurtle, ProgrammingEditorPalette.Embroidery).foreach { palette =>
      val config = SnapCodeEditorConfig.forPalette(palette)
      palette.layout match {
        case PaletteLayout.NativeSnap =>
          assertEquals(config.libraryTabs, SnapCodeEditorConfig.StandardSnapCategories)
          assert(config.libraryTabs.forall(_.useNativeCategory))
        case PaletteLayout.CatalogTabs(tabs) =>
          assertEquals(config.libraryTabs.map(_.name), tabs.map(_.toString))
          assertEquals(config.libraryTabs.map(_.selectableElements.map(_.id)), tabs.map(SnapPaletteCatalog.selectorsForTab))
          assert(config.parts.libraryCategories)
        case PaletteLayout.Mixed(selectors, _, _) =>
          assertEquals(config.libraryTabs.flatMap(_.selectableElements.map(_.id)), selectors)
          assert(!config.parts.libraryCategories)
      }
    }
  }

  test("Embroidery uses motion, pen and control without stitch blocks") {
    val config = SnapCodeEditorConfig.forPalette(ProgrammingEditorPalette.Embroidery)
    assertEquals(config.libraryTabs.map(_.name), List("Motion", "Pen", "Control"))
    assert(!config.libraryTabs.flatMap(_.selectableElements).exists(_.id == "runningStitch"))
    assert(!config.libraryTabs.exists(_.includeVariableControls))
  }

  test("the Embroidery workbook's introductory tasks offer only the intended native blocks") {
    import it.evadid.workbook.content.CreateEmbroideryWorkbook
    import it.evadid.workbook.interactions.programming.ProgrammingExercise
    val ids = Seq("embroidery-square-commands", "embroidery-square-repeat").map(ElementId(_))
    val tasks = CreateEmbroideryWorkbook().createWorkbook.allChildrenFullSubtree.collect {
      case task: ProgrammingExercise if ids.contains(task.elementId) => task
    }
    assertEquals(tasks.map(_.elementId), ids)
    tasks.zipWithIndex.foreach { (task, index) =>
      val tabs = SnapCodeEditorConfig.forProgramming(task.editorConfig).libraryTabs
      val selectors = tabs.flatMap(_.selectableElements.map(_.id)).toSet
      // Console output (`say`) belongs to every exercise.
      assertEquals(selectors, Set("receiveGo", "forward", "turnLeft", "bubble") ++ Option.when(index == 1)("doRepeat"))
      assert(tabs.forall(tab => !tab.includeVariableControls && !tab.includeMakeBlockButton))
    }
  }

  test("inline mixed palettes reach the editor in selector order, including an empty palette") {
    List(List("receiveGo", "turn", "forward", "doRepeat"), Nil).foreach { selectors =>
      val config = SnapCodeEditorConfig.forPalette(ProgrammingEditorPalette.Custom(PaletteLayout.Mixed(selectors)))
      assertEquals(config.libraryTabs.size, 1)
      assertEquals(config.libraryTabs.head.selectableElements.map(_.id), selectors)
      assert(!config.libraryTabs.head.useNativeCategory)
      assert(!config.parts.libraryCategories)
    }
  }

  test("inline category palettes select only the requested categories and retain their controls") {
    import it.evadid.vm.state.snap.SnapBlockCatalog.PaletteTab
    val tabs = List(PaletteTab.Variables, PaletteTab.Motion)
    val config = SnapCodeEditorConfig.forPalette(ProgrammingEditorPalette.Custom(PaletteLayout.CatalogTabs(tabs)))
    assertEquals(config.libraryTabs.map(_.name), List("Variables", "Motion"))
    assertEquals(config.libraryTabs.map(_.selectableElements.map(_.id)), tabs.map(SnapPaletteCatalog.selectorsForTab))
    assert(config.libraryTabs.head.includeVariableControls)
    assert(config.libraryTabs.head.includeMakeBlockButton)
    assert(config.parts.libraryCategories)
  }

}
