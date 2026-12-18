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

  private val turtleExercise = ProgrammingEditorConfig(allowedDependencies = Seq(KnownDependencies.turtle, KnownDependencies.system),
    allowedStructures = Set(ProgramStructure.Repeat, ProgramStructure.Operators, ProgramStructure.Variables,
      ProgramStructure.Functions, ProgramStructure.Collections))

  test("a grouped palette offers exactly the blocks of the ungrouped one") {
    val categories = Map("receiveGo" -> "control", "doRepeat" -> "control", "forward" -> "motion", "bubble" -> "looks",
      "reportNewList" -> "lists", "doSetVar" -> "variables", "down" -> "embroidery")
    val grouped = SnapCodeEditorConfig.forProgramming(turtleExercise.copy(groupedPalette = true)).groupedBy(categories.get)
    assertEquals(grouped.libraryTabs.flatMap(_.selectableElements.map(_.id)).toSet, selectors(turtleExercise).toSet)
  }

  test("the blocks of the commands and structures an exercise introduces are marked new, also when grouped") {
    val config = turtleExercise.copy(groupedPalette = true, allowedStructures = Set(ProgramStructure.Repeat, ProgramStructure.Conditional),
      newCommands = Set(BeCallableReference.turtle("right"), BeCallableReference.turtle("goto")),
      newStructures = Set(ProgramStructure.Conditional, ProgramStructure.WhileLoop))
    val blocks = SnapCodeEditorConfig.forProgramming(config).groupedBy(_ => Some("other")).libraryTabs.flatMap(_.selectableElements)
    assertEquals(blocks.filter(_.isNew).map(_.id).toSet, Set("turn", "gotoXY", "doIf", "doIfElse"))
  }
}
