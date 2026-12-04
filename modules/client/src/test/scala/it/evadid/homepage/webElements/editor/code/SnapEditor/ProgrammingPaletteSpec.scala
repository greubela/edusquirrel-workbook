package it.evadid.homepage.webElements.editor.code.SnapEditor

import it.evadid.workbook.interactions.programming.{ProgramStructure, ProgrammingEditorConfig}

import it.evadid.vm.code.defining.BeCallableReference
import it.evadid.vm.conversion.dependencies.KnownDependencies
import munit.FunSuite

class ProgrammingPaletteSpec extends FunSuite {
  private def selectors(config: ProgrammingEditorConfig): Seq[String] =
    SnapCodeEditorConfig.forProgramming(config).libraryTabs.flatMap(_.selectableElements.map(_.id))

  test("permitted dependency methods and controls generate the drag-and-drop palette") {
    val config = ProgrammingEditorConfig(
      allowedDependencies = Seq(KnownDependencies.turtle),
      allowedStructures = Set(ProgramStructure.Repeat),
      allowedCommands = Some(Set(BeCallableReference.turtle("forward"), BeCallableReference.turtle("right"))))
    assertEquals(selectors(config), Seq("receiveGo", "doRepeat", "forward", "turn"))
    val tab = SnapCodeEditorConfig.forProgramming(config).libraryTabs.head
    assert(!tab.includeMakeBlockButton)
    assert(!tab.includeVariableControls)
    assert(!tab.useNativeCategory)
  }

  test("function and variable creation follow the same shared permissions") {
    val config = ProgrammingEditorConfig(allowedDependencies = Nil,
      allowedStructures = Set(ProgramStructure.Variables, ProgramStructure.Functions))
    val native = SnapCodeEditorConfig.forProgramming(config)
    assert(native.libraryTabs.head.includeMakeBlockButton)
    assert(native.libraryTabs.head.includeVariableControls)
    assert(!selectors(config).contains("forward"))
    assert(!selectors(config).contains("doRepeat"))
    assert(selectors(config).contains("doSetVar"))
  }

  test("console and web blocks are offered only for enabled dependencies") {
    val config = ProgrammingEditorConfig(allowedDependencies = Seq(KnownDependencies.system, KnownDependencies.fetchText),
      allowedStructures = Set.empty)
    assertEquals(selectors(config).toSet, Set("receiveGo", "bubble", "doThink", "reportURL"))
    assertEquals(selectors(config.copy(allowedDependencies = Nil)), Seq("receiveGo"))
  }
}
